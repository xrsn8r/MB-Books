// Written for MB Books: the engine extensions expect, on top of the one its own addons run in.
package app.cash.quickjs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import com.dokar.quickjs.QuickJs as Engine

class QuickJs private constructor(private val engine: Engine) : Closeable {
    fun evaluate(script: String): Any? = evaluate(script, "?")
    /** Whole numbers come as Int where they fit, like the engine extensions were written for gives them. */
    fun evaluate(script: String, fileName: String): Any? = when (val v = runBlocking { engine.evaluate<Any?>(script, fileName) }) {
        is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else v.toDouble()
        is List<*> -> v.toTypedArray()
        Unit -> null
        else -> v
    }
    fun compile(sourceCode: String, fileName: String): ByteArray = engine.compile(sourceCode, fileName)
    fun execute(bytecode: ByteArray): Any? = runBlocking { engine.evaluate<Any?>(bytecode) }
    override fun close() = engine.close()

    companion object { @JvmStatic fun create(): QuickJs = QuickJs(Engine.create(Dispatchers.Default)) }
}
