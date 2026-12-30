package app.materialbox.testext

import android.content.Context
import androidx.preference.EditTextPreference
import app.cash.quickjs.QuickJs
import app.cash.quickjs.QuickJsException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.sourcePreferences
import kotlin.time.Instant
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.zstd.Zstd
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Evaluator
import org.jsoup.select.NodeVisitor
import rx.Observable
import rx.Subscriber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Does what extensions do to the app's libraries: replaces their functions, and uses each of them. Anything missing or locked stops it from starting. */
@OptIn(ExperimentalSerializationApi::class)
internal object Everything {
    private fun same(what: String, wanted: Any?, got: Any?) { if (wanted != got) throw IllegalStateException("$what: wanted $wanted, got $got") }

    @Serializable private data class Entry(@ProtoNumber(1) val title: String, @ProtoNumber(2) val number: Int = 0) { val long get() = title.length }
    @Serializable private class Shelf(@Serializable(OneOrMore::class) val entries: List<Entry>)
    private object OneOrMore : JsonTransformingSerializer<List<Entry>>(ListSerializer(Entry.serializer())) {
        override val descriptor: SerialDescriptor get() = super.descriptor
        override fun transformDeserialize(element: JsonElement) = if (element is JsonArray) element else JsonArray(listOf(element))
        override fun transformSerialize(element: JsonElement) = (element as JsonArray).singleOrNull() ?: element
    }
    @Serializable private sealed interface Answer
    @Serializable private class Good(val value: String) : Answer
    @Serializable private class Bad(val error: String) : Answer
    private object EitherWay : JsonContentPolymorphicSerializer<Answer>(Answer::class) {
        override val descriptor: SerialDescriptor get() = super.descriptor
        override fun selectDeserializer(element: JsonElement): DeserializationStrategy<Answer> = if ("error" in element.jsonObject) Bad.serializer() else Good.serializer()
    }
    private object Shout : KSerializer<String> {
        override val descriptor = PrimitiveSerialDescriptor("Shout", PrimitiveKind.STRING)
        override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value.lowercase())
        override fun deserialize(decoder: Decoder) = decoder.decodeString().uppercase()
    }

    private class Own(private val text: String) : RequestBody() {
        override fun contentType() = "text/plain".toMediaType(); override fun contentLength() = text.length.toLong(); override fun isOneShot() = false; override fun isDuplex() = false
        override fun writeTo(sink: BufferedSink) { sink.writeUtf8(text) }
    }
    /** Turns every byte around, like sites that scramble their pictures need. */
    private class Unscrambled(from: Source) : ForwardingSource(from) {
        override fun read(sink: Buffer, byteCount: Long): Long { val b = Buffer(); val n = super.read(b, byteCount); if (n > 0) sink.write(b.readByteArray().map { (it.toInt() xor 1).toByte() }.toByteArray()); return n }
        override fun timeout() = super.timeout(); override fun toString() = "Unscrambled"
    }
    private class Answered(private val body: BufferedSource) : ResponseBody() { override fun contentType() = null; override fun contentLength() = -1L; override fun source() = body }
    private object Jar : CookieJar { override fun loadForRequest(url: HttpUrl) = listOf(Cookie.parse(url, "a=b")!!); override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {} }
    private object Bold : Evaluator() { override fun matches(root: Element, element: Element) = element.tagName() == "b"; override fun toString() = "bold"; override fun cost() = 1 }

    private interface Tools { fun add(a: Int, b: Double): Double; fun say(text: String?): String? }
    private interface Script { fun twice(text: String): String; fun count(all: Array<String>): Int }

    private class Longest : Comparator<String> { override fun compare(a: String, b: String) = a.length - b.length }
    private class Numbers : AbstractMutableList<Int>() {
        private val all = ArrayList<Int>(); override val size get() = all.size; override fun get(index: Int) = all[index]; override fun add(index: Int, element: Int) = all.add(index, element); override fun removeAt(index: Int) = all.removeAt(index); override fun set(index: Int, element: Int) = all.set(index, element)
        override fun contains(element: Int) = all.contains(element); override fun indexOf(element: Int) = all.indexOf(element); override fun iterator() = all.iterator(); override fun toString() = "$all"; override fun clear() = all.clear()
    }

    fun check(source: ConfigurableSource) {
        // The private side of the source, which some extensions replace.
        eu.kanade.tachiyomi.source.online.HttpSource::class.java.getDeclaredField("headers\$delegate").let { f -> f.isAccessible = true; val old = f.get(source) as Lazy<*>; f.set(source, lazy { old.value }); same("headers", old.value, (source as eu.kanade.tachiyomi.source.online.HttpSource).headers) }
        // How pages are loaded. Many extensions refuse to run without Mihon's own steps, look for them by name, and unpack the answers themselves.
        val steps = (source as eu.kanade.tachiyomi.source.online.HttpSource).client.newBuilder()
        same("steps", emptyList<String>(), listOf("UncaughtExceptionInterceptor", "UserAgentInterceptor", "CloudflareInterceptor") - steps.interceptors().map { it.javaClass.simpleName }.toSet())
        same("no unpacking", 0, (steps.interceptors() + steps.networkInterceptors()).count { it is okhttp3.CompressionInterceptor })
        val json: Json = Injekt.get(); val site = "http://a.example/".toHttpUrl()
        // Kotlin's own classes. A reference like Entry::title replaces a function of one.
        val all = listOf(Entry("Long one", 2), Entry("One", 1)); same("references", listOf(1, 2), all.sortedBy(Entry::number).map(Entry::number)); same("lengths", listOf(8, 3), all.map(Entry::long))
        same("function references", "ONE", listOf("one").map(String::uppercase).single()); val ref = Entry::title; same("variables", "title One", "${ref.name} ${ref.get(all[1])}")
        same("own lists", "[1, 2]", Numbers().apply { add(1); add(2) }.toString()); same("comparators", "One", all.map { it.title }.minWithOrNull(Longest()))
        same("texts", "a-b", Regex("(\\w) (\\w)").replace("a b") { "${it.groupValues[1]}-${it.groupValues[2]}" }); same("flows", listOf(1, 2), runBlocking { flow { emit(1); emit(2) }.toList() })
        // JSON, protobuf, XML and dates
        same("one or more", "One", json.decodeFromString<Shelf>("""{"entries":{"title":"One"}}""").entries.single().title); same("either way", "no", (json.decodeFromString(EitherWay, """{"error":"no"}""") as Bad).error); same("own kinds", "HI", json.decodeFromString(Shout, "\"hi\""))
        val pb: ProtoBuf = Injekt.get(); same("protobuf", all[0], pb.decodeFromByteArray(Entry.serializer(), pb.encodeToByteArray(Entry.serializer(), all[0]))); val xml: XML = Injekt.get(); same("xml", all[0], xml.decodeFromString(Entry.serializer(), xml.encodeToString(Entry.serializer(), all[0])))
        same("dates", "2026-01-31", LocalDate.parse("2026-01-31").toString()); same("moments", 0L, Instant.parse("1970-01-01T00:00:00Z").toEpochMilliseconds())
        // Loading
        val sent = Buffer().also { MultipartBody.Builder("x").setType(MultipartBody.FORM).addFormDataPart("f", "n", Own("hello")).build().writeTo(it) }.readUtf8(); same("uploads", true, "hello" in sent)
        same("answers", "hello", Answered(Unscrambled(Buffer().writeUtf8("idmmn")).buffer()).string()); same("cookies", "b", Jar.loadForRequest(site).single().value); same("zstd", "zstd", Zstd.encoding)
        // Pages
        val page = Jsoup.parse("<p>a <b>c</b></p>"); same("own selectors", "c", page.select(Bold).text()); var seen = 0; page.traverse(object : NodeVisitor { override fun head(node: org.jsoup.nodes.Node, depth: Int) { seen++ } }); same("visitors", true, seen > 3)
        // Old extensions' streams
        var last = 0; Observable.just(1, 2).map { it * 2 }.subscribe(object : Subscriber<Int>() { override fun onStart() { request(5) }; override fun onNext(t: Int) { last = t }; override fun onCompleted() { last++ }; override fun onError(e: Throwable) = throw e }); same("streams", 5, last)
        // Scripts
        QuickJs.create().use { js ->
            js.set("tools", Tools::class.java, object : Tools { override fun add(a: Int, b: Double) = a + b; override fun say(text: String?) = text?.let { "$it!" } })
            same("scripts calling", "3.5 hi! null", js.evaluate("tools.add(1, 2.5) + ' ' + tools.say('hi') + ' ' + tools.say(null)")); js.evaluate("var words = { twice: function(t) { return t + t }, count: function(a) { return a.length } }")
            val words = js.get("words", Script::class.java); same("calling scripts", "o\"o\"", words.twice("o\"")); same("lists for scripts", 2, words.count(arrayOf("a", "b"))); same("numbers", 7, js.evaluate("3 + 4")); same("lists", "a", (js.evaluate("['a', 1]") as Array<*>)[0])
            same("compiled", 9, js.execute(js.compile("4 + 5", "x.js"))); same("problems", true, try { js.evaluate("throw new Error('no')"); false } catch (e: QuickJsException) { true })
        }
        // Settings
        source.sourcePreferences().edit().putString("seen", "yes").commit(); same("settings", "yes", source.getSourcePreferences().getString("seen", null)); val context: Context = Injekt.get()
        same("own settings", true, object : EditTextPreference(context) { override fun getPersistedString(defaultReturnValue: String?) = "own"; override fun callChangeListener(newValue: Any?) = true; override fun getSummary(): CharSequence = "own" }.callChangeListener("x"))
    }
}
