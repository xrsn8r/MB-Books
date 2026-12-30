// Written for MB Books: the engine extensions expect, on top of the one its own addons run in.
package app.cash.quickjs

import com.dokar.quickjs.binding.define
import java.io.Closeable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import com.dokar.quickjs.QuickJs as Engine

class QuickJsException @JvmOverloads constructor(message: String, @Suppress("UNUSED_PARAMETER") jsStackTrace: String? = null) : RuntimeException(message)

class QuickJs private constructor(private val engine: Engine) : Closeable {
    fun evaluate(script: String): Any? = evaluate(script, "?")
    fun evaluate(script: String, fileName: String): Any? = run { engine.evaluate<Any?>(script, fileName) }
    fun compile(sourceCode: String, fileName: String): ByteArray = try { engine.compile(sourceCode, fileName) } catch (e: Exception) { throw e.asTheirs() }
    fun execute(bytecode: ByteArray): Any? = run { engine.evaluate<Any?>(bytecode) }

    /** Scripts can call [object]'s functions, as [name]. */
    fun <T : Any> set(name: String, type: Class<T>, `object`: T) {
        val all = functions(type); require(type.isInstance(`object`)) { "${`object`.javaClass} is not an instance of $type" }
        engine.define(name) {
            for (m in all) function(m.name) { a ->
                try { toScript(m.invoke(`object`, *Array(m.parameterCount) { i -> fit(a.getOrNull(i), m.parameterTypes[i]) })) } catch (e: InvocationTargetException) { throw e.targetException }
            }
        }
    }

    /** The script's object [name], to call its functions from here. */
    fun <T : Any> get(name: String, type: Class<T>): T {
        val all = functions(type).map { it.name }
        val missing = evaluate("(function(){ var o = globalThis[${quoted(name)}]; if (typeof o !== 'object' || o === null) return ''; return ${all.joinToString(",", "[", "]") { quoted(it) }}.filter(function(f){ return typeof o[f] !== 'function' }).join() || null })()")
        if (missing == "") throw QuickJsException("A global JavaScript object called $name was not found")
        if (missing != null) throw QuickJsException("JavaScript global $name has no method called $missing")
        return type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { p, m, a ->
            when {
                m.declaringClass != Any::class.java -> fit(evaluate("globalThis[${quoted(name)}][${quoted(m.name)}](${a.orEmpty().joinToString(",", transform = ::written)})"), m.returnType)
                m.name == "equals" -> p === a[0]; m.name == "hashCode" -> System.identityHashCode(p); else -> "QuickJsProxy{name=$name, type=${type.name}}"
            }
        })!!
    }
    override fun close() = engine.close()

    private fun run(work: suspend () -> Any?): Any? = try { fromScript(runBlocking { work() }) } catch (e: Exception) { throw e.asTheirs() }
    private fun Exception.asTheirs(): Exception = if (this is CancellationException || this is QuickJsException) this else QuickJsException(message ?: "The script failed").also { it.initCause(this) }

    companion object {
        @JvmStatic fun create(): QuickJs = QuickJs(Engine.create(Dispatchers.Default))

        private fun functions(type: Class<*>): List<Method> {
            if (!type.isInterface) throw UnsupportedOperationException("Only interfaces can be bound. Received: $type")
            if (type.interfaces.isNotEmpty()) throw UnsupportedOperationException("$type must not extend other interfaces")
            type.methods.groupBy { it.name }.forEach { (n, l) -> if (l.size > 1) throw UnsupportedOperationException("$n is overloaded in $type") }
            // A function of a private interface can only be called this way.
            return type.methods.toList().onEach { it.isAccessible = true }
        }
        /** Whole numbers come as Int where they fit, like the engine extensions were written for gives them. */
        private fun fromScript(v: Any?): Any? = when (v) { is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else v.toDouble(); is List<*> -> v.map(::fromScript).toTypedArray(); Unit -> null; else -> v }
        private fun toScript(v: Any?): Any? = when (v) { is Int -> v.toLong(); is Float -> v.toDouble(); is Array<*> -> v.map(::toScript); else -> v }
        private fun fit(v: Any?, type: Class<*>): Any? = when {
            type == Void.TYPE -> null
            v is Number -> when (type.kotlin.javaObjectType) { Integer::class.java -> v.toInt(); java.lang.Double::class.java -> v.toDouble(); java.lang.Long::class.java -> v.toLong(); java.lang.Float::class.java -> v.toFloat(); else -> fromScript(v) }
            type.isArray && (v is List<*> || v is Array<*>) -> { val l = if (v is List<*>) v else (v as Array<*>).toList(); java.lang.reflect.Array.newInstance(type.componentType!!, l.size).also { a -> l.forEachIndexed { i, x -> java.lang.reflect.Array.set(a, i, fit(x, type.componentType!!)) } } }
            else -> fromScript(v)
        }
        // These two would end a line inside a script's text.
        private fun quoted(s: String) = JsonPrimitive(s).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        private fun written(v: Any?): String = when (v) { null -> "null"; is String -> quoted(v); is Double -> if (v.isNaN() || v.isInfinite()) "$v" else "($v)"; is Number, is Boolean -> "($v)"; is Array<*> -> v.joinToString(",", "[", "]", transform = ::written); else -> throw IllegalArgumentException("Unsupported Java type ${v.javaClass.name}") }
    }
}
