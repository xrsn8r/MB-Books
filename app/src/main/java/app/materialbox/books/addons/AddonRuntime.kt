package app.materialbox.books.addons

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import java.io.IOException
import java.net.URI
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/** What an addon keeps between visits. */
interface AddonMemory {
    fun get(key: String): String?
    fun set(key: String, value: String?)
    fun keys(): List<String> = emptyList()
}

class AddonException(message: String) : IOException(message)

/**
 * Runs an addon in the format of the Cinder reader: a JavaScript program that gives an object to `__cinderExport`.
 * It lives in an engine of its own with nothing in it but the language and `cinder`, so it can't see the phone, your
 * library or other addons. Every question gets a fresh engine, a limit on memory, and [PATIENCE_MS] to answer.
 * Plugins for other readers run in it too, with the [libraries] that those expect.
 */
class AddonRuntime internal constructor(private val web: AddonWeb, /** What it's called in messages. */ private val kind: String = "addon", private val libraries: (() -> String)? = null) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Calls [function] of the addon in [script]; null when it has none by that name. [args] are JSON. */
    suspend fun call(script: String, memory: AddonMemory, function: String, vararg args: JsonElement, patienceMs: Long = PATIENCE_MS): JsonElement? {
        require(function.all { it.isLetterOrDigit() })
        val thread = Executors.newSingleThreadExecutor { Thread(null, it, "addon", 2L * 1024 * 1024).apply { isDaemon = true } }
        val own = thread.asCoroutineDispatcher()
        try {
            val answer = try {
                withTimeout(patienceMs) { withContext(own) { ask(own, script, memory, function, args.toList()) } }
            } catch (e: TimeoutCancellationException) { throw AddonException("This $kind took too long to answer") }
            val error = (answer["error"] as? JsonPrimitive)?.contentOrNull
            if (error != null) throw AddonException(error.take(300))
            return answer["value"]?.takeIf { it !is JsonNull }
        } finally { own.close() }
    }

    private suspend fun ask(own: kotlinx.coroutines.CoroutineDispatcher, script: String, memory: AddonMemory, function: String, args: List<JsonElement>): JsonObject = coroutineScope {
        val done = CompletableDeferred<String>()
        val engine = QuickJs.create(own).apply { memoryLimit = 96L * 1024 * 1024; maxStackSize = 1024L * 1024 }
        val pages = AddonHtml()
        engine.function("__done") { a -> done.complete(a[0] as String); null }
        engine.function("__page") { a -> page(pages, a) }
        engine.function("__url") { a -> resolve(a[0] as String, a[1] as? String) }
        engine.function("__base64") { a -> if (a[1] == true) (a[0] as String).toByteArray(Charsets.ISO_8859_1).toByteString().base64() else (a[0] as String).decodeBase64()?.toByteArray()?.toString(Charsets.ISO_8859_1) }
        engine.function("__store") { a ->
            val key = a[1] as String
            when (a[0]) { "get" -> memory.get(key); "set" -> { memory.set(key, a[2] as? String); null }; "keys" -> JsonArray(memory.keys().filter { it.startsWith(key) }.map(::JsonPrimitive)).toString(); else -> { memory.set(key, null); null } }
        }
        engine.function("__decode") { a -> (a[0] as String).decodeBase64()?.toByteArray()?.toString(runCatching { charset(a[1] as String) }.getOrDefault(Charsets.UTF_8))?.removePrefix("\uFEFF") }
        engine.asyncFunction("__sleep") { a -> delay((a[0] as Number).toLong().coerceIn(0, 60_000)); null }
        engine.asyncFunction("__fetch") { a ->
            // A problem goes back as an answer, so the addon can try something else.
            runCatchingAnswer { web.fetch(a[0] as String, json.parseToJsonElement(a[1] as String).jsonObject, a[2] == true).toString() }
        }
        val running: Job = launch {
            try {
                engine.evaluate<Any?>("globalThis.__more = ${libraries != null};", "more.js"); engine.evaluate<Any?>(SETUP, "setup.js")
                libraries?.let { engine.evaluate<Any?>(it(), "libraries.js") }
                engine.evaluate<Any?>("(function(){\n$script\n})();", "addon.js")
                engine.evaluate<Any?>("__call(${JsonPrimitive(function)}, ${JsonPrimitive(JsonArray(args).toString())});", "call.js")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                done.complete(JsonObject(mapOf("error" to JsonPrimitive("This $kind doesn't work: ${e.message?.lineSequence()?.firstOrNull()}"))).toString())
            }
        }
        try { json.parseToJsonElement(done.await()).jsonObject } finally { withContext(NonCancellable) { running.cancelAndJoin(); engine.close() } }
    }

    private suspend fun runCatchingAnswer(block: suspend () -> String): String = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
        JsonObject(mapOf("error" to JsonPrimitive(e.message ?: "Can't reach that address"))).toString()
    }

    private fun page(pages: AddonHtml, a: Array<Any?>): Any? {
        fun n(i: Int) = (a[i] as Number).toInt()
        return when (a[0]) {
            "html" -> pages.html(a[1] as String); "xml" -> pages.xml(a[1] as String)
            "all" -> pages.find(n(1), a[2] as String, false).joinToString(","); "one" -> pages.find(n(1), a[2] as String, true).firstOrNull() ?: -1
            "attr" -> pages.attr(n(1), a[2] as String); "text" -> pages.text(n(1)); "inside" -> pages.inside(n(1)); "tag" -> pages.tag(n(1))
            "children" -> pages.children(n(1)).joinToString(","); "parent" -> pages.parent(n(1)) ?: -1
            else -> null
        }
    }

    /** An address in its parts as JSON, or null when it isn't one. */
    private fun resolve(address: String, base: String?): String? = runCatching {
        fun tidy(s: String) = s.trim().replace(" ", "%20").replace("|", "%7C").replace("[", "%5B").replace("]", "%5D").replace("\"", "%22").replace("{", "%7B").replace("}", "%7D")
        var u = URI(tidy(address))
        if (!u.isAbsolute) { val b = URI(tidy(base ?: return null)); u = if (tidy(address).startsWith("?")) URI(b.toString().substringBefore('#').substringBefore('?') + tidy(address)) else b.resolve(u) }
        if (u.scheme == null) return null
        val path = u.rawPath.orEmpty().ifEmpty { if (u.host != null) "/" else u.rawSchemeSpecificPart.orEmpty().substringBefore('?') }
        val query = u.rawQuery ?: u.takeIf { it.isOpaque }?.rawSchemeSpecificPart?.substringAfter('?', "").orEmpty()
        JsonObject(mapOf(
            "protocol" to JsonPrimitive(u.scheme.lowercase() + ":"), "username" to JsonPrimitive(u.rawUserInfo?.substringBefore(':').orEmpty()),
            "hostname" to JsonPrimitive(u.host?.lowercase().orEmpty()), "port" to JsonPrimitive(if (u.port < 0 || u.port == mapOf("http" to 80, "https" to 443)[u.scheme.lowercase()]) "" else "${u.port}"),
            "pathname" to JsonPrimitive(path), "search" to JsonPrimitive(if (query.isEmpty()) "" else "?$query"), "hash" to JsonPrimitive(u.rawFragment?.let { "#$it" }.orEmpty()),
        )).toString()
    }.getOrNull()

    companion object {
        const val PATIENCE_MS = 45_000L

        /** What an addon finds when it starts. */
        private val SETUP = """
(function (g) {
  const done = g.__done, page = g.__page, parts = g.__url, b64 = g.__base64, store = g.__store, sleep = g.__sleep, get = g.__fetch, decode = g.__decode, more = g.__more;
  for (const n of ["__done", "__page", "__url", "__base64", "__store", "__sleep", "__fetch", "__decode", "__more"]) delete g[n];
  const list = s => s ? s.split(",").map(n => new Page(Number(n))) : [];
  class Page {
    constructor(n) { Object.defineProperty(this, "_n", { value: n }); }
    querySelector(s) { const n = page("one", this._n, String(s)); return n < 0 ? null : new Page(n); }
    querySelectorAll(s) { return list(page("all", this._n, String(s))); }
    find(s) { return this.querySelectorAll(s); }
    attr(name) { const v = page("attr", this._n, String(name)); return v === null ? undefined : v; }
    getAttribute(name) { return page("attr", this._n, String(name)); }
    text() { return page("text", this._n); }
    html() { return page("inside", this._n); }
    children() { return list(page("children", this._n)); }
    parent() { const n = page("parent", this._n); return n < 0 ? null : new Page(n); }
    get textContent() { return this.text(); }
    get innerHTML() { return this.html(); }
    get tagName() { return page("tag", this._n); }
  }
  const enc = s => encodeURIComponent(s).replace(/%20/g, "+"), dec = s => { try { return decodeURIComponent(s.replace(/\+/g, " ")); } catch (e) { return s; } };
  class URLSearchParams {
    constructor(from) {
      this._p = [];
      if (typeof from === "string") for (const x of from.replace(/^\?/, "").split("&")) { if (!x) continue; const i = x.indexOf("="); this._p.push(i < 0 ? [dec(x), ""] : [dec(x.slice(0, i)), dec(x.slice(i + 1))]); }
      else if (from && typeof from[Symbol.iterator] === "function") for (const [k, v] of from) this._p.push([String(k), String(v)]);
      else if (from) for (const k of Object.keys(from)) this._p.push([k, String(from[k])]);
    }
    _changed() { if (this._u) { const s = this.toString(); this._u.search = s ? "?" + s : ""; } }
    append(k, v) { this._p.push([String(k), String(v)]); this._changed(); }
    delete(k) { this._p = this._p.filter(x => x[0] !== k); this._changed(); }
    get(k) { const x = this._p.find(x => x[0] === k); return x ? x[1] : null; }
    getAll(k) { return this._p.filter(x => x[0] === k).map(x => x[1]); }
    has(k) { return this._p.some(x => x[0] === k); }
    set(k, v) { const x = this._p.find(x => x[0] === k); if (x) { x[1] = String(v); this._p = this._p.filter(y => y === x || y[0] !== k); this._changed(); } else this.append(k, v); }
    forEach(f) { for (const [k, v] of this._p) f(v, k, this); }
    entries() { return this._p.map(x => x.slice())[Symbol.iterator](); }
    keys() { return this._p.map(x => x[0])[Symbol.iterator](); }
    values() { return this._p.map(x => x[1])[Symbol.iterator](); }
    [Symbol.iterator]() { return this.entries(); }
    toString() { return this._p.map(x => enc(x[0]) + "=" + enc(x[1])).join("&"); }
  }
  class URL {
    constructor(address, base) {
      const p = parts(String(address), base === undefined ? null : String(base));
      if (p === null) throw new TypeError("Invalid URL");
      Object.assign(this, JSON.parse(p)); this.password = "";
      const q = new URLSearchParams(this.search); Object.defineProperty(q, "_u", { value: this }); Object.defineProperty(this, "searchParams", { value: q });
    }
    get host() { return this.hostname + (this.port ? ":" + this.port : ""); }
    get origin() { return this.protocol + "//" + this.host; }
    get href() { return this.protocol + (this.hostname ? "//" + this.host : "") + this.pathname + this.search + this.hash; }
    toString() { return this.href; }
    toJSON() { return this.href; }
  }
  let next = 1; const waiting = new Set();
  g.setTimeout = (f, ms, ...a) => { const id = next++; waiting.add(id); sleep(Number(ms) || 0).then(() => { if (waiting.delete(id)) f(...a); }); return id; };
  g.clearTimeout = id => { waiting.delete(id); };
  class AbortSignal { constructor() { this.aborted = false; this._l = []; } addEventListener(_, f) { this._l.push(f); } removeEventListener(_, f) { this._l = this._l.filter(x => x !== f); } throwIfAborted() { if (this.aborted) throw this.reason; } }
  class AbortController { constructor() { this.signal = new AbortSignal(); } abort(why) { const s = this.signal; if (s.aborted) return; s.aborted = true; s.reason = why || new Error("Aborted"); for (const f of s._l) f({ type: "abort" }); if (s.onabort) s.onabort(); } }
  Object.assign(g, { URL, URLSearchParams, AbortController, AbortSignal, atob: s => { const v = b64(String(s), false); if (v === null) throw new Error("Invalid base64"); return v; }, btoa: s => b64(String(s), true), window: undefined });
  const plain = o => { const r = {}; for (const k of ["method", "headers", "body", "bodyEncoding", "timeout", "redirect"]) if (o && o[k] !== undefined) r[k] = k === "body" && o[k] instanceof URLSearchParams ? o[k].toString() : o[k]; return JSON.stringify(r); };
  const load = async (url, o, raw) => {
    if (o && o.signal && o.signal.aborted) throw o.signal.reason || new Error("Aborted");
    const r = JSON.parse(await get(String(url), plain(o), raw)); if (r.error) throw new Error(r.error);
    r.ok = r.status >= 200 && r.status < 300; return r;
  };
  const text = s => String(s == null ? "" : s), box = name => ({
    async get(k) { const v = store("get", name + k); return v === null ? undefined : JSON.parse(v); },
    async set(k, v) { store("set", name + k, v === undefined ? null : JSON.stringify(v)); },
    async delete(k) { store("delete", name + k); },
  });
  const quiet = () => {}; g.console = { log: quiet, warn: quiet, error: quiet, info: quiet, debug: quiet };
  const browser = async () => { throw new Error("This source needs a browser check, which MB Books can't do yet"); };
  g.cinder = {
    fetch: (url, o) => load(url, o, false),
    fetchBase64: async (url, o) => (await load(url, o, true)).data,
    // Most sites answer without a browser as well.
    fetchBrowser: (url, o) => load(url, o, false), fetchBrowserCaptured: (url, o) => load(url, o, false),
    fetchBrowserBinary: browser, executeBrowserScript: browser, verifyWebsite: browser, getBrowserSessionHeaders: async () => ({}),
    parseHTML: s => new Page(page("html", text(s))), parseXML: s => new Page(page("xml", text(s))),
    resolveUrl: (a, base) => { try { return new URL(a, base).href; } catch (e) { return text(a); } },
    normalizeText: s => new Page(page("html", text(s))).text().replace(/\s+/g, " ").trim(),
    extractJsonLd: s => new Page(page("html", text(s))).querySelectorAll('script[type="application/ld+json"]').map(e => { try { return JSON.parse(e.html()); } catch (x) { return null; } }).filter(Boolean),
    store: box("s:"), secureStore: box("s:"), features: {}, log: quiet, warn: quiet, error: quiet,
  };
  if (more) g.__kit = { load, store, base64: b64, decode };
  g.module = { exports: {} }; g.exports = g.module.exports; g.__cinderExport = undefined;
  g.__call = async (name, args) => {
    let out;
    try {
      const m = g.module.exports, given = g.__cinderExport || m.default || m, addon = g.__wrap ? g.__wrap(given) : given;
      const f = addon && addon[name];
      let v = name === "about" ? addon : typeof f === "function" ? await f.apply(addon, JSON.parse(args)) : null;
      if (v && typeof v[Symbol.asyncIterator] === "function") { const all = []; for await (const x of v) all.push(...(Array.isArray(x) ? x : [x])); v = all; }
      out = JSON.stringify({ value: v === undefined ? null : v });
    } catch (e) { out = JSON.stringify({ error: text(e && e.message || e) || "This addon has a problem" }); }
    done(out);
  };
})(globalThis);
""".trimIndent()
    }
}
