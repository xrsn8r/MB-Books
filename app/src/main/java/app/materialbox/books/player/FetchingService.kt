package app.materialbox.books.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.materialbox.books.BooksApp
import app.materialbox.books.MainActivity
import app.materialbox.books.R
import app.materialbox.books.data.Fetch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Shows that books are being downloaded, and keeps that going in the background. */
class FetchingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val fetching = (application as BooksApp).container.fetching
        // Refused once Android's hours for today are used up: then it goes on for as long as the app is open.
        try { ServiceCompat.startForeground(this, ID, notification(this, fetching.state.value.values), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } catch (_: IllegalStateException) { return stopSelf() }
        scope.launch {
            var said = 0L
            fetching.state.collect { all ->
                val busy = all.values.filter { it.problem == null }
                if (busy.isEmpty()) return@collect stopSelf()
                val now = System.currentTimeMillis()
                if (now - said > 800) { said = now; manager.notify(ID, notification(this@FetchingService, busy)) }
            }
        }
    }
    /** Android gives this kind of work a number of hours a day. What wasn't finished can be started again in the app. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val CHANNEL = "downloads"; private const val ID = 2
        /** Not startForegroundService: that ends the app when the service isn't allowed to show itself after all. */
        fun start(context: Context) { runCatching { context.startService(Intent(context, FetchingService::class.java)) } }

        private fun notification(context: Context, busy: Collection<Fetch>) = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(busy.singleOrNull()?.let { "Downloading ${it.title}" } ?: "Downloading ${busy.size} books")
            .setProgress(100, (busy.mapNotNull { it.part }.average().takeIf { !it.isNaN() } ?: 0.0).times(100).toInt(), busy.all { it.part == null })
            .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setOngoing(true).setShowWhen(false).setOnlyAlertOnce(true).build()
    }
}
