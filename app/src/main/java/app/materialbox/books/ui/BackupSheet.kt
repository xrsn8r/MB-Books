package app.materialbox.books.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Backup
import app.materialbox.books.data.restore
import app.materialbox.books.sync.SyncedBooks
import app.materialbox.common.attempt
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BackupSheet(onClose: () -> Unit) = GlassSheet(onClose) {
    val app = LocalAppContainer.current; val context = LocalContext.current; val scope = rememberCoroutineScope()
    var keys by rememberSaveable { mutableStateOf(false) }; var found by remember { mutableStateOf<Backup?>(null) }; var said by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) scope.launch { said = attempt { context.write(uri, Backup.of(app, keys).text()) }.fold({ "Saved" }, { "It couldn't be saved there" }) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { said = null; val text = attempt { context.read(uri) }.getOrElse { said = "That file can't be read"; return@launch }; found = attempt { Backup.read(text) }.getOrElse { said = it.message; null } }
    }
    SheetTitle(if (found == null) "Backup" else "Restore this backup?")
    // Goes on when the sheet is closed.
    BackupBox(found, keys, said, { keys = it }, { said = null; save.launch("mb-books-${LocalDate.now()}.json") }, { said = null; open.launch(arrayOf("*/*")) }, { found = null }) { b ->
        found = null; scope.launch { said = attempt { app.scope.async { attempt { app.restore(b) } }.await().getOrThrow() }.fold({ "Restored" }, { "It couldn't be restored" }) }
    }
}

private suspend fun Context.write(uri: Uri, text: String) = withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
private suspend fun Context.read(uri: Uri) = withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }

@Composable
internal fun BackupBox(found: Backup?, keys: Boolean, said: String?, onKeys: (Boolean) -> Unit, onSave: () -> Unit, onOpen: () -> Unit, onNo: () -> Unit, onRestore: (Backup) -> Unit) = Column(Modifier.padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    @Composable fun words(text: String) = Text(text, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
    fun count(n: Int, what: String) = if (n == 0) null else "$n $what${if (n == 1) "" else "s"}"
    if (found == null) {
        words("Your library with places, bookmarks and highlights, your addons and settings, in one file. The books themselves and your sign-ins are never in it.")
        GlassCard(Modifier.padding(horizontal = 18.dp)) { Line("Include keys", "Your OpenRouter and Google Books keys, and what you filled in for addons. Then keep the file to yourself.") { Toggle(keys, "Include keys", onKeys) } }
        Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { PillButton("Save a backup", null, bright = true, onClick = onSave); PillButton("Restore", null, onClick = onOpen) }
        said?.let { words(it) }
    } else {
        words(listOfNotNull(count(found.count(SyncedBooks.BOOK), "book"), count(found.count(SyncedBooks.MARK), "highlight"), count(found.count(SyncedBooks.PAGE), "bookmark"), count(found.count("addon"), "addon"), "settings", "keys".takeIf { found.hasKeys }).joinToString(", ").replaceFirstChar { it.uppercase() } + ". Your settings are replaced, and the rest is added to what's here.")
        Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { PillButton("Restore", null, bright = true) { onRestore(found) }; PillButton("Cancel", null, onClick = onNo) }
    }
}
