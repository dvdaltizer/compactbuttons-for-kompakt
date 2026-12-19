package app.kompaktkeys

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent

/** Carries out an [Action] from the accessibility service (which may open apps from the background). */
class Actions(private val service: AccessibilityService, private val mappings: Mappings, private val asks: AppAsks) {
    /** The app in front, set by the service; used to pick which volume a plain press steps. */
    var front: () -> String? = { null }
    private val audio = service.getSystemService(AudioManager::class.java)
    private val vibrator = service.getSystemService(Vibrator::class.java)
    private val players = PlayerLink(service, { front() }, { playing })
    private val refresh = Refresh(service)
    private val panel = Panel(service) { torch() }
    private val cameras = service.getSystemService(CameraManager::class.java)
    private val torchId: String? = runCatching {
        cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
    }.getOrNull()
    /** The torch's real state, as the camera service reports it (Mudita's control panel can turn it on or off too). */
    private var torchOn = false
    private val torchWatch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) torchOn = enabled }
    }

    init { cameras.registerTorchCallback(torchWatch, android.os.Handler(android.os.Looper.getMainLooper())) }

    fun close() {
        cameras.unregisterTorchCallback(torchWatch)
        players.close()
    }

    fun run(action: Action) {
        if (action == Action.None) return
        Log.i(TAG, "Run ${action.javaClass.simpleName}")
        if (mappings.vibrate) runCatching { vibrator.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)) }
        runCatching {
            when (action) {
                Action.None -> Unit
                is Action.Flashlight -> panel.toggle(action.light)
                Action.Camera -> launch(MUDITA_CAMERA)
                is Action.OpenApp -> launch(action.pkg)
                is Action.Call -> if (granted(service, Need.Phone)) open(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", action.number, null)))
                // MuditaOS's Settings is com.android.settings, restyled: these open its Wi‑Fi screen, and Bluetooth and
                // USB (Known Devices is one row down there; it can't be opened on its own).
                Action.Wifi -> open(Intent(Settings.ACTION_WIFI_SETTINGS))
                Action.Bluetooth -> open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

                // With the control panel open, its own slider moves, so it shows the change; otherwise the setting.
                Action.BrightnessUp -> if (!panel.stepBrightness(up = true)) brightness(up = true)
                Action.BrightnessDown -> if (!panel.stepBrightness(up = false)) brightness(up = false)
                Action.ScreenLight -> panel.toggleScreenLight {}
                Action.RingVibrate -> audio.ringerMode =
                    if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL

                Action.PlayPause -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                Action.Next -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
                Action.Previous -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

                // A quick sideways swipe across the middle, as a finger turns an e-reader's page.
                Action.PageNext -> swipe(0.85f, 0.5f, 0.15f, 0.5f)
                Action.PagePrevious -> swipe(0.15f, 0.5f, 0.85f, 0.5f)

                is Action.Player -> players.send(action)

                Action.RefreshScreen -> refresh.flash()
                Action.Lock -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                Action.Screenshot -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
        }.onFailure { Log.w(TAG, "Couldn't run ${action.code}", it) }
    }

    /** The usual job of a key with nothing set for that gesture: a volume step with the system's own panel, or play/pause. */
    fun plain(input: Input) {
        when (input) {
            Input.VolumeUp -> volume(AudioManager.ADJUST_RAISE)
            Input.VolumeDown -> volume(AudioManager.ADJUST_LOWER)
            Input.Headset -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            Input.BothVolume -> Unit
        }
    }

    /** Whether anything is playing, for the while-playing-audio settings. */
    val playing get() = audio.isMusicActive

    /** In a call, or while the phone rings, the buttons do what they always do (silence the ringer, call volume). */
    val inCall get() = audio.mode != AudioManager.MODE_NORMAL

    private fun torch() { torchId?.let { cameras.setTorchMode(it, !torchOn) } }

    /**
     * A volume step. Taking the keys means the app in front never sees them, so its own choice of volume is lost;
     * an app that wants the media volume (a game) says so with `<meta-data android:name=
     * "app.kompaktkeys.volume" android:value="media" />`. Everything else gets the system's usual pick.
     */
    private fun volume(direction: Int) {
        val stream = if (asks.wantsMedia(front())) AudioManager.STREAM_MUSIC else AudioManager.USE_DEFAULT_STREAM_TYPE
        audio.adjustSuggestedStreamVolume(direction, stream, AudioManager.FLAG_SHOW_UI)
    }

    /** Opens an app by package; nothing if it isn't installed (no Android stand-in). */
    private fun launch(pkg: String) { service.packageManager.getLaunchIntentForPackage(pkg)?.let(::open) }

    private fun open(intent: Intent) = service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))

    private fun media(code: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    /**
     * Sets the screen's light (manual) to the next level on [BRIGHTNESS]'s ladder, whose bottom step is off. Off is
     * written as Mudita's control panel writes it: brightness 1, with the level it had saved beside it, so the panel
     * shows its light button as off and its own button brings that level back.
     */
    private fun brightness(up: Boolean) {
        if (!granted(service, Need.WriteSettings)) return
        val resolver = service.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val now = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val next = nextBrightness(now, up)
        if (next == now) return
        fun write() {
            if (next == LIGHT_OFF) Settings.System.putInt(resolver, STORED_BRIGHTNESS, now)
            else if (now == LIGHT_OFF) Settings.System.putInt(resolver, STORED_BRIGHTNESS, -1)
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
        }
        // Into and out of off goes through the control panel's light button: the setting alone only dims it.
        if (next == LIGHT_OFF || now == LIGHT_OFF) panel.toggleScreenLight(::write) else write()
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val m = service.resources.displayMetrics
        val path = Path().apply { moveTo(m.widthPixels * x1, m.heightPixels * y1); lineTo(m.widthPixels * x2, m.heightPixels * y2) }
        service.dispatchGesture(GestureDescription.Builder().addStroke(StrokeDescription(path, 0, 200)).build(), null, null)
    }

    companion object {
        const val TAG = "KompaktKeys"
        const val MUDITA_CAMERA = "com.mudita.camera"
        /**
         * MuditaOS's light off: brightness 1, as its control panel sets it (its slider runs 1 to 255, and 1 is off).
         * 0 isn't off there: the light stays at its last level.
         */
        const val LIGHT_OFF = 1
        /** Where the control panel keeps the level the light had before it was turned off (-1 while it's on). */
        const val STORED_BRIGHTNESS = "STORED_SCREEN_BRIGHTNESS"
        /** Brightness levels, a clear step apart, from off up to full (the system's scale runs to 255). */
        // No 32: on the Kompakt it looked no dimmer than 64, so off seemed to take one press too many.
        val BRIGHTNESS = intArrayOf(LIGHT_OFF, 64, 112, 160, 208, 255)

        /** The next level up or down from [now]; anything below the dimmest light (an older version's 0) steps down to off. */
        fun nextBrightness(now: Int, up: Boolean): Int =
            if (up) BRIGHTNESS.firstOrNull { it > maxOf(now, LIGHT_OFF) } ?: BRIGHTNESS.last()
            else BRIGHTNESS.lastOrNull { it < now } ?: LIGHT_OFF

        /** Whether [action] can run on this phone: the flashlight needs a flash, Camera needs Mudita's camera app, a
         *  player's command Clearcast or Books (whichever has it). */
        fun available(context: Context, action: Action) = when (action) {
            is Action.Flashlight -> torchAvailable(context)
            Action.Camera -> installed(context, MUDITA_CAMERA)
            is Action.Player -> PlayerApp.entries.any { it.takes(action) && it.installed(context) }
            else -> true
        }

        private fun installed(context: Context, pkg: String) =
            runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

        private fun torchAvailable(context: Context) = runCatching {
            val cameras = context.getSystemService(CameraManager::class.java)
            cameras.cameraIdList.any { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrDefault(false)

        /** Whether the user has granted what [need] stands for. */
        fun granted(context: Context, need: Need): Boolean = when (need) {
            Need.WriteSettings -> Settings.System.canWrite(context)
            Need.Phone -> context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        }

        /** The screen where the user grants [need] ([Need.Phone] is asked for in the app instead). */
        fun grantIntent(context: Context, need: Need): Intent? = when (need) {
            Need.WriteSettings -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
            Need.Phone -> null
        }
    }
}
