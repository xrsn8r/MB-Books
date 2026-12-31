package app.materialbox.books.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.common.ContinueAs
import app.materialbox.common.FamilyKeyButton
import app.materialbox.common.FamilyPicture
import app.materialbox.common.FamilySheet
import app.materialbox.common.Joining
import app.materialbox.common.OfferFamilyAccount
import app.materialbox.common.attempt
import app.materialbox.common.rememberFamilyAccount

// What this app shares with MaterialBox and MB Music on the same phone.

private val sheet: FamilySheet = { close, content -> GlassSheet(close, full = true) { InWhite { content() } } }

/** The parts the apps share use the main colour of each app. Here that's the one of the text. */
@Composable
private fun InWhite(content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    MaterialTheme(c.copy(primary = c.onSurface, onPrimary = c.surface), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
}

/** One's picture at the top of Settings, which leads to the other apps. */
@Composable
internal fun FamilyFace() {
    val app = LocalAppContainer.current; val s by app.sync.state.collectAsLive(); val me = s.profile
    LaunchedEffect(me?.id) { if (me != null) attempt { app.sync.refreshProfile() } }
    FamilyPicture(app.family, me?.name, me?.color ?: 0, me?.avatar, onTap = null, tapLabel = null, sheet)
}

@Composable
private fun rememberJoining(): Joining {
    val app = LocalAppContainer.current; val prefs by app.prefs.value.collectAsLive(); val hasKey = prefs?.aiKey != null
    return remember(app, hasKey) {
        Joining(
            signIn = { account, server, code, pin -> app.sync.joinWithCode(server, code, account.profile, pin) },
            keyFor = "For books suggested to you".takeIf { !hasKey },
            // The account may have brought one along by now.
            useKey = { if (app.prefs.get().aiKey == null) app.picks.useKey(it) },
        )
    }
}

/** Offers to continue with the account of another app, once. */
@Composable
internal fun OfferAccount() {
    val app = LocalAppContainer.current; val s by app.sync.state.collectAsLive()
    OfferFamilyAccount(app.family, !s.signedIn, rememberJoining(), sheet)
}

/** The same under Sync, for as long as nobody is signed in. */
@Composable
internal fun ContinueWithAccount() {
    val family = LocalAppContainer.current.family; val account = rememberFamilyAccount(family, signedOut = true) ?: return
    InWhite { ContinueAs(family, account, rememberJoining(), modifier = Modifier.padding(horizontal = 24.dp)) }
}

@Composable
internal fun SharedKey(onKept: () -> Unit) { val app = LocalAppContainer.current; InWhite { FamilyKeyButton(app.family) { app.picks.useKey(it); onKept() } } }
