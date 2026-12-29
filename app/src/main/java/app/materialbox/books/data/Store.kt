package app.materialbox.books.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

internal val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }

/** Written next to the old one first, so being closed halfway never leaves half a file. */
internal fun File.writeWhole(bytes: ByteArray) {
    parentFile?.mkdirs()
    val half = File(parentFile, "$name.half")
    half.writeBytes(bytes)
    Files.move(half.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** One value kept in [file]. Null until it was read; a file that can't be read is set aside instead of written over. */
class Store<T : Any>(private val file: File, private val type: KSerializer<T>, private val empty: T) {
    private val lock = Mutex()
    private val state = MutableStateFlow<T?>(null)
    val value: StateFlow<T?> = state
    /** The file was there, but it couldn't be read. */
    @Volatile var damaged = false; private set

    suspend fun get(): T = state.value ?: lock.withLock { read() }

    /** A page that closes meanwhile doesn't stop it halfway. Without room to write, the change lasts until the app closes or the next one fits. */
    suspend fun update(change: (T) -> T): T = lock.withLock {
        withContext(NonCancellable) {
            val before = read(); val after = change(before)
            if (after != before) { withContext(Dispatchers.IO) { try { file.writeWhole(AppJson.encodeToString(type, after).toByteArray()) } catch (_: IOException) {} }; state.value = after }
            after
        }
    }

    private suspend fun read(): T = state.value ?: withContext(Dispatchers.IO) {
        if (!file.exists()) empty
        else runCatching { AppJson.decodeFromString(type, file.readText()) }.getOrElse { damaged = true; file.renameTo(File(file.parentFile, "${file.name}.broken")); empty }
    }.also { state.value = it }
}
