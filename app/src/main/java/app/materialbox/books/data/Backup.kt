package app.materialbox.books.data

import app.materialbox.books.AppContainer
import app.materialbox.books.ai.AiModel
import app.materialbox.books.sync.SyncedBooks
import app.materialbox.books.sync.SyncedSettings
import app.materialbox.common.Change
import app.materialbox.common.Id
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** What syncing knows, in a file. The files of books and sign-ins are never in it, and keys and what's filled in for addons only when you ask for it. */
@Serializable
data class Backup(val mbBooks: Int, val entries: List<Entry> = emptyList(), val aiModel: AiModel? = null, val aiKey: String? = null) {
    @Serializable data class Entry(val kind: String, val key: String, val value: JsonElement)

    fun text() = AppJson.encodeToString(serializer(), this)
    fun count(kind: String) = entries.count { it.kind == kind }
    val hasKeys get() = aiKey != null || entries.any { it.kind == "setting" && it.key == SyncedSettings.GOOGLE }

    companion object {
        private const val FORM = 1

        suspend fun of(app: AppContainer, keys: Boolean): Backup {
            val all = app.bookParts.entries() + app.readParts.entries() + app.addonParts.entries(settings = keys) + app.declinedParts.entries() + app.settingParts.entries().filterKeys { keys || it.key != SyncedSettings.GOOGLE }
            val p = app.prefs.get()
            return Backup(FORM, all.map { (id, v) -> Entry(id.kind, id.key, v) }, p.aiModel, p.aiKey.takeIf { keys })
        }

        /** Fails with words for the screen. */
        fun read(text: String): Backup {
            val b = runCatching { AppJson.decodeFromString(serializer(), text) }.getOrElse { error("That isn't a backup of MB Books") }
            check(b.mbBooks <= FORM) { "That backup is from a newer MB Books. Update the app first." }
            return b
        }
    }
}

/** Settings are replaced. Books, addons and what you marked are added to what's here, and of a book that's in both, the place you were at last counts. */
suspend fun AppContainer.restore(b: Backup) {
    val here = (bookParts.entries() + readParts.entries() + addonParts.entries() + declinedParts.entries())
    fun JsonElement.opened() = runCatching { jsonObject["opened"]?.jsonPrimitive?.longOrNull }.getOrNull() ?: 0
    val new = b.entries.filter { e -> val mine = here[Id(e.kind, e.key)]; mine == null || e.kind == SyncedBooks.PLACE && e.value.opened() > mine.opened() }.map { Change(Id(it.kind, it.key), it.value) }
    for (part in listOf(bookParts, readParts, addonParts, declinedParts, settingParts)) new.filter { it.id.kind in part.kinds && part.knows(it.id) }.takeIf { it.isNotEmpty() }?.let { part.apply(it) }
    prefs.update { p -> p.copy(aiKey = b.aiKey ?: p.aiKey, aiModel = b.aiModel ?: p.aiModel) }
}
