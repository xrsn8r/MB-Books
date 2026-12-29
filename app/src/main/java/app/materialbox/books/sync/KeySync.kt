package app.materialbox.books.sync

import app.materialbox.books.ai.AiModel
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.Store
import app.materialbox.common.Handover
import app.materialbox.common.LoginReply
import app.materialbox.common.PairClaim
import app.materialbox.common.PairCode
import app.materialbox.common.PairSecret
import app.materialbox.common.SyncException
import app.materialbox.common.SyncServer
import app.materialbox.common.attempt
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient

/**
 * Shares the OpenRouter key and the model with MaterialBox, through your own sync server. They're in the space every
 * profile there shares; nothing else in it is touched. An empty value is a removed one. The newest change wins.
 */
class KeySync(http: OkHttpClient, file: File, private val prefs: Store<Prefs>, private val scope: CoroutineScope, private val deviceName: String, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Agreed(val value: String, val at: Long)
    @Serializable data class Kept(val server: String? = null, val token: String? = null, val agreed: Map<String, Agreed> = emptyMap(), val last: Long = 0, val problem: String? = null)

    /** The server takes values as JSON, unlike the spaces it can't read. */
    @Serializable private data class Entry(val kind: String, val key: String, val value: JsonElement? = null, val updatedAt: Long, val deleted: Boolean = false)
    @Serializable private data class Body(val profile: String, val since: Long, val changes: List<Entry>)
    @Serializable private data class Reply(val seq: Long, val changes: List<Entry>, val more: Boolean)
    /** The model as MaterialBox writes it. */
    @Serializable private data class Model(
        val id: String, val name: String, val promptPrice: Double? = null, val completionPrice: Double? = null, val structured: Boolean = false, val lowEffort: Boolean = false,
        val limitsTokens: Boolean = false, val maxAnswer: Int? = null, val canSkipThinking: Boolean = false,
    )

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val api = SyncServer(http, json)
    private val store = Store(file, Kept.serializer(), Kept()); private val turn = Mutex()
    val state: StateFlow<Kept?> = store.value
    private val _busy = MutableStateFlow(false); val busy: StateFlow<Boolean> = _busy

    fun start() {
        scope.launch {
            store.get(); sync()
            prefs.value.filterNotNull().map(::values).distinctUntilChanged().drop(1).collectLatest { delay(SETTLE_MS); sync() }
        }
    }
    /** The app is back on the screen: the key may have changed elsewhere. */
    fun appOpened() { scope.launch { if (now() - store.get().last > REST_MS) sync() } }

    /** Signs in with the code that another signed-in device shows. */
    suspend fun signIn(address: String, typed: String) {
        val server = SyncServer.address(address)
        val c = api.read(PairCode.serializer(), api.call("POST", "$server/api/pair/claim", body = api.body(PairClaim.serializer(), PairClaim(typed.trim(), deviceName, Handover().publicKey))))
        val until = now() + c.expiresInSeconds.coerceAtMost(300) * 1000
        while (now() < until) {
            delay(c.intervalSeconds * 1000L)
            val (status, text) = attempt { api.raw("POST", "$server/api/pair/poll", body = api.body(PairSecret.serializer(), PairSecret(c.secret))) }.getOrNull() ?: continue
            when (status) {
                200 -> { val token = api.read(LoginReply.serializer(), text).token; turn.withLock { store.update { Kept(server, token) } }; return sync() }
                202, 429 -> continue
                410 -> break
                else -> throw api.refusal(status, text)
            }
        }
        throw SyncException("This code has expired. Get a new one.")
    }

    /** The key stays here and on the server. */
    suspend fun signOut() = turn.withLock {
        val k = store.get(); attempt { api.call("POST", (k.server ?: return@withLock) + "/api/logout", k.token) }
        store.update { Kept(server = k.server) }; Unit
    }

    /** What went wrong is in [state]. */
    suspend fun sync() = turn.withLock {
        val k = store.get(); val token = k.token ?: return@withLock; _busy.value = true
        try { attempt { exchange(k, k.server!!, token) }.onFailure { e ->
            store.update { if ((e as? SyncException)?.code == 401) Kept(server = k.server, problem = e.message) else it.copy(problem = if (e is SyncException) e.message else "The key couldn't be synced. Try again later.") }
        } } finally { _busy.value = false }
    }

    private suspend fun exchange(k: Kept, server: String, token: String) {
        val mine = values(prefs.get()); val theirs = pull(server, token, emptyList()); val agreed = k.agreed.toMutableMap(); val send = mutableListOf<Entry>(); val take = mutableMapOf<String, String>()
        for (name in NAMES) {
            val here = mine.getValue(name); val there = theirs[name]; val before = agreed[name]
            val text = there?.takeIf { !it.deleted }?.value.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            // What the account has comes before what a newly signed in phone brings along.
            val changedHere = if (before == null) text.isEmpty() && here.isNotEmpty() else here != before.value
            if (changedHere) { val at = maxOf(now(), (there?.updatedAt ?: 0) + 1); send += Entry(KIND, name, JsonPrimitive(here), at); agreed[name] = Agreed(here, at) }
            else if (there != null && there.updatedAt != before?.at) {
                // Something this app can't read is left alone.
                if (name != MODEL || text.isEmpty() || model(text) != null) { if (text != here) take[name] = text; agreed[name] = Agreed(text, there.updatedAt) }
            }
        }
        if (send.isNotEmpty()) pull(server, token, send)
        val after = if (take.isEmpty()) mine else values(prefs.update { p ->
            // Changed here in the meantime: that's sent next time.
            val still = values(p); var next = p
            take[KEY]?.takeIf { still[KEY] == mine[KEY] }?.let { next = next.copy(aiKey = it.ifEmpty { null }) }
            take[MODEL]?.takeIf { still[MODEL] == mine[MODEL] }?.let { next = next.copy(aiModel = model(it)) }
            next
        })
        // Remembered as this app writes it, so MaterialBox's extra details don't look like a change here.
        store.update { it.copy(agreed = agreed.mapValues { (name, a) -> if (name in take) a.copy(value = after.getValue(name)) else a }, last = now(), problem = null) }
    }

    private suspend fun pull(server: String, token: String, changes: List<Entry>): Map<String, Entry> {
        val all = mutableMapOf<String, Entry>(); var since = 0L; var send = changes
        while (true) {
            val r = api.read(Reply.serializer(), api.call("POST", "$server/api/sync", token, api.body(Body.serializer(), Body(EVERYONE, since, send)))); send = emptyList()
            r.changes.filter { it.kind == KIND && it.key in NAMES }.associateByTo(all) { it.key }; since = r.seq
            if (!r.more) return all
        }
    }

    private fun values(p: Prefs) = mapOf(KEY to p.aiKey.orEmpty(), MODEL to p.aiModel?.let { m -> json.encodeToString(Model.serializer(), Model(m.id, m.name, m.promptPrice, m.answerPrice, m.structured, m.lowEffort, m.maxAnswer != null, m.maxAnswer ?: 0, m.canSkipThinking)) }.orEmpty())
    private fun model(text: String): AiModel? = runCatching { json.decodeFromString(Model.serializer(), text) }.getOrNull()?.let { m ->
        AiModel(m.id, m.name, m.promptPrice, m.completionPrice, m.structured, m.lowEffort, m.canSkipThinking, if (m.limitsTokens) m.maxAnswer?.takeIf { it > 0 } ?: LONGEST else null)
    }

    private companion object {
        const val KIND = "setting"; const val KEY = "openrouter_key"; const val MODEL = "openrouter_model"; val NAMES = listOf(KEY, MODEL)
        const val EVERYONE = "_account"; const val SETTLE_MS = 2_000L; const val REST_MS = 10 * 60_000L; const val LONGEST = 16_000
    }
}
