package app.kompaktkeys

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/**
 * the author's listening apps, which take [Action.Player] commands through their media sessions: from this app only (they
 * check the caller's package), carried out with their own settings (skip lengths, speeds, chapters). [lacks]: commands
 * one doesn't have (Books has no intros to skip).
 */
enum class PlayerApp(val pkg: String, private val lacks: Set<String> = emptySet(), code: String = pkg, val formerly: String? = null) {
    // CompactCast. InkApps refuses "android" in a package name, so from 1.0.55 (Nov 27, 2026) it's app.kompakt.podcasts,
    // no longer app.clearcast.android. Its code kept the old name, and with it its player's (see [service]).
    Clearcast("app.kompakt.podcasts", code = "app.clearcast.android", formerly = "app.clearcast.android"),
    Books("app.kompakt.books", lacks = setOf("skip_intro")),
    // White noise takes the two that mean anything for a sound with no chapters: play, and the 15-minute sleep timer.
    WhiteNoise("app.kompakt.whitenoise", lacks = setOf("skip_back", "skip_ahead", "next_chapter", "previous_chapter", "skip_intro", "speed", "sleep_chapter"));

    /** The player's class, named for the app's code, which isn't always its package. */
    val service = "$code.play.PlaybackService"

    fun takes(action: Action.Player) = action.command !in lacks

    fun installed(context: Context) = context.packageManager.getLaunchIntentForPackage(pkg) != null

    companion object {
        fun of(pkg: String?) = entries.firstOrNull { it.pkg == pkg }
    }
}

/**
 * Sends player commands to whichever of [PlayerApp] is playing, else to the one played last. Played last is the last
 * one this has seen playing: one it sent a command to, or one found playing just after audio started or stopped while
 * it was in front. Until then, Clearcast, as when it was the only one.
 */
class PlayerLink(private val context: Context, private val front: () -> String?, private val playing: () -> Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = context.getSharedPreferences("players", Context.MODE_PRIVATE)
    private val controllers = HashMap<PlayerApp, ListenableFuture<MediaController>>()
    /** Lets go a little after the last command, so the players aren't kept running for nothing. */
    private val release = Runnable { controllers.values.forEach(MediaController::releaseFuture); controllers.clear() }

    private var last: PlayerApp?
        get() = PlayerApp.of(prefs.getString(LAST, null))
        set(value) { prefs.edit().putString(LAST, value?.pkg).apply() }

    /** Play pressed or stopped in Clearcast or Books, on screen: a moment later, whether it's that one playing. */
    private val watch = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val app = PlayerApp.of(front()) ?: return
            main.postDelayed({ reach(app) { if (it?.playingNow == true) last = app } }, 1_000)
        }
    }

    init { audio.registerAudioPlaybackCallback(watch, main) }

    fun send(action: Action.Player) {
        val installed = PlayerApp.entries.filter { it.installed(context) }
        val fallback = last?.takeIf { it in installed } ?: installed.firstOrNull() ?: return
        // Only while audio plays can one of them be playing: the one played last is asked first, as it most likely is.
        val candidates = if (playing()) listOf(fallback) + (installed - fallback) else emptyList()
        findPlaying(candidates) { found ->
            val app = found ?: fallback
            if (!app.takes(action)) return@findPlaying
            last = app
            reach(app) { controller ->
                runCatching { controller?.sendCustomCommand(SessionCommand(PREFIX + action.command, Bundle.EMPTY), Bundle.EMPTY) }
                    .onFailure { Log.w(Actions.TAG, "Couldn't send ${action.command} to ${app.name}", it) }
            }
        }
    }

    fun close() {
        audio.unregisterAudioPlaybackCallback(watch)
        main.removeCallbacksAndMessages(null)
        release.run()
    }

    private fun findPlaying(candidates: List<PlayerApp>, done: (PlayerApp?) -> Unit) {
        val app = candidates.firstOrNull() ?: return done(null)
        reach(app) { if (it?.playingNow == true) done(app) else findPlaying(candidates.drop(1), done) }
    }

    /** Connects to [app]'s session (or reuses the connection), then [use]s it; null when it can't be reached. */
    private fun reach(app: PlayerApp, use: (MediaController?) -> Unit) {
        // A connection whose player has since been closed (stopped in the background, updated) carries nothing: it's
        // let go, and a new one starts the player again.
        controllers[app]?.takeIf { it.isDone && !runCatching { it.get().isConnected }.getOrDefault(false) }?.let {
            MediaController.releaseFuture(it)
            controllers.remove(app)
        }
        val future = controllers.getOrPut(app) {
            MediaController.Builder(context, SessionToken(context, ComponentName(app.pkg, app.service))).buildAsync()
        }
        future.addListener({
            val controller = runCatching { future.get() }
                .onFailure { Log.w(Actions.TAG, "Couldn't reach ${app.name}", it); controllers.remove(app) }.getOrNull()
            use(controller)
        }, ContextCompat.getMainExecutor(context))
        main.removeCallbacks(release)
        main.postDelayed(release, 15_000)
    }

    /** Playing, or about to once it's loaded. */
    private val MediaController.playingNow get() = isPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING)

    companion object {
        /** The commands are named for this app, so they can't be mistaken for anyone else's. */
        const val PREFIX = "app.kompaktkeys."
        private const val LAST = "last"
    }
}
