package app.kompaktkeys

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat

/**
 * Sees the volume and headset buttons before any app does (while the screen is on) and runs what the user set for a
 * double or triple press or a hold, in the app in front, while something plays, or everywhere. A button with nothing
 * set is passed through untouched, and so is every other key, and every key in an app left alone: one the user picked,
 * or one that keeps the buttons for itself ([AppAsks.keepsKeys]). While the volume slider shows, the volume buttons
 * only change the volume ([SliderPass]).
 */
class KeyService : AccessibilityService() {
    private lateinit var mappings: Mappings
    private lateinit var actions: Actions
    private lateinit var presses: Presses
    private val asks = AppAsks(this)
    private val handler = Handler(Looper.getMainLooper())
    private val slider = SliderPass(::sliderShowing)
    /** The app in front, from window changes; the buttons are left alone in the apps the user picked and those that ask. */
    private var front: String? = null
    /** An app installed again or updated may have changed what it asks for. */
    private val reinstalled = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { intent.data?.schemeSpecificPart?.let(asks::forget) }
    }
    /** The screen went off under a held button: its release may never be seen, so the press ends here. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (::presses.isInitialized) presses.reset()
            slider.reset()
        }
    }

    override fun onServiceConnected() {
        mappings = Mappings(this)
        actions = Actions(this, mappings, asks)
        actions.front = { front }
        val timer = object : Timer {
            override fun after(ms: Long, block: () -> Unit): Any = Runnable(block).also { handler.postDelayed(it, ms) }
            override fun cancel(token: Any) = handler.removeCallbacks(token as Runnable)
        }
        // What each gesture does is looked up as it happens: in the app in front, while playing or not.
        presses = Presses(timer, { input, g -> mappings.resolve(front, actions.playing, input, g) },
            actions::run, actions::plain)
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        // Exported, as only Android sends these.
        ContextCompat.registerReceiver(this, reinstalled, changes, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /**
     * Keeps [front] on the app being used. Only an app's own window counts: not this app's place line or flash, the keyboard,
     * or Mudita's control panel and other system windows, which would otherwise take an app's settings away while
     * they show (and after, as closing them sends nothing).
     */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Buttons' own screens count (they're an app like any other); its place line and flash are overlays, caught below.
        if (pkg == SYSTEM_UI) return
        val type = runCatching { windows.firstOrNull { it.id == event.windowId }?.type }.getOrNull()
        if (type != null && type != AccessibilityWindowInfo.TYPE_APPLICATION) return
        front = pkg
    }

    /** The app whose window is active now, read from the window list (so it's right even just after an update). */
    private fun frontNow(): String? = runCatching {
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }?.root?.packageName?.toString()
    }.getOrNull()

    /**
     * Whether Android's volume slider is on screen: a system window holding SystemUI's volume dialog, found by its view
     * ID, so in any language.
     */
    private fun sliderShowing(): Boolean = runCatching {
        windows.any { w ->
            w.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                w.root?.let { it.packageName == SYSTEM_UI && it.findAccessibilityNodeInfosByViewId(VOLUME_DIALOG).isNotEmpty() } == true
        }
    }.getOrDefault(false)

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!::presses.isInitialized) return false
        val input = Input.ofKey(event.keyCode) ?: return false
        val fresh = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        if (fresh) {
            frontNow()?.let { front = it }
            presses.onFresh(input)
        }
        // While the volume slider shows, a new press of a volume button just changes the volume.
        if (slider.passes(input, event.action, fresh, presses.busy(input))) return false
        // A press already under way is seen through to its end, whatever changed meanwhile.
        if (!presses.busy(input) && (!presses.handles(input) || actions.inCall || front in mappings.leftAlone || asks.keepsKeys(front))) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> presses.onDown(input)
            KeyEvent.ACTION_UP -> presses.onUp(input)
        }
        return true
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (::actions.isInitialized) {
            actions.close()
            unregisterReceiver(reinstalled)
            unregisterReceiver(screenOff)
        }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        /** The volume slider's own view in SystemUI (Android 12's VolumeDialogImpl). */
        private const val VOLUME_DIALOG = "$SYSTEM_UI:id/volume_dialog"

        /** Whether the user has turned the service on in Accessibility. */
        fun enabled(context: Context): Boolean {
            val me = ComponentName(context, KeyService::class.java)
            val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
