package app.materialbox.books.sync

import app.materialbox.common.SyncEngine
import app.materialbox.common.SyncSpace
import app.materialbox.common.Synced
import java.io.File
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

/** Keeps your library, places, highlights, addons and settings the same on every device. The files of books aren't sent. */
class BooksSync(http: OkHttpClient, file: File, scope: CoroutineScope, deviceName: String, parts: List<Synced>, now: () -> Long = System::currentTimeMillis) :
    SyncEngine(SyncSpace("books", version = 1, name = "MB Books", locked = "your books were"), http, file, scope, deviceName, parts, now) {
    /** The server and this phone's token for it. */
    val signIn: Pair<String, String>? get() = signedInTo

    companion object {
        /** Up to 0.5.0 one could sign in for the OpenRouter key alone. That sign-in goes on, and only has to be given a profile. */
        fun takeOver(old: File, new: File) { runCatching { if (!new.exists() && old.exists()) old.copyTo(new) } }
    }
}
