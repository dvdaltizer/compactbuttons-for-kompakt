package app.kompaktkeys

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Mudita's warm or cold flashlight, or both, and the screen's light off and on. MuditaOS lets only its own control panel
 * do these (the commands behind it are kept for system apps), so this does what a finger would: a swipe down from the
 * top opens the panel, its button is pressed, and Back closes it. It looks for nothing in the panel but those buttons and the brightness slider
 * (see [stepBrightness]), by their names. If the
 * panel doesn't appear, or its buttons aren't there, [fallback] runs (the plain torch).
 */
class Panel(private val service: AccessibilityService, private val fallback: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    /** What runs when the panel doesn't show what was looked for. */
    private var failed: () -> Unit = {}

    /** Warm, cold, or both: Mudita's torch alone lights only the cold LED, so both presses both buttons. */
    fun toggle(light: Light) = open(when (light) { Light.Warm -> listOf(WARM); Light.Cold -> listOf(COLD); Light.Both -> listOf(WARM, COLD) }, fallback)

    /**
     * The screen's light off, or back on at its level from before, by the panel's own light button. Writing brightness 1
     * as the panel does dims the light only to its lowest outside the panel, so off and back on go through the button.
     * [otherwise] runs if the panel or its button doesn't appear.
     */
    fun toggleScreenLight(otherwise: () -> Unit) = open(listOf(LIGHT), otherwise)

    /** Opens the panel with a swipe down from the top, presses [ids] in turn, and closes it. */
    private fun open(ids: List<String>, otherwise: () -> Unit) {
        if (busy) return
        // Already open: its buttons are pressed where they are, and it stays open.
        if (find(PANEL) != null) {
            val buttons = ids.map(::find)
            if (buttons.all { it != null }) { buttons.forEach { it!!.performAction(AccessibilityNodeInfo.ACTION_CLICK) }; return }
        }
        busy = true
        failed = otherwise
        val m = service.resources.displayMetrics
        val swipe = Path().apply { moveTo(m.widthPixels / 2f, 1f); lineTo(m.widthPixels / 2f, m.heightPixels * 0.6f) }
        val sent = service.dispatchGesture(GestureDescription.Builder().addStroke(StrokeDescription(swipe, 0, 250)).build(),
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = press(ids, 0)
                override fun onCancelled(gestureDescription: GestureDescription?) = giveUp()
            }, null)
        if (!sent) giveUp()
    }

    /** Waits for the panel (up to about two seconds), presses the buttons, then closes the panel. */
    private fun press(ids: List<String>, tries: Int) {
        val buttons = ids.map(::find)
        when {
            buttons.all { it != null } -> {
                buttons.forEach { it!!.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                main.postDelayed({ close(); busy = false }, CLOSE_MS)
            }
            tries < TRIES -> main.postDelayed({ press(ids, tries + 1) }, WAIT_MS)
            else -> giveUp()
        }
    }

    private fun giveUp() {
        close()
        busy = false
        failed()
    }

    /**
     * With the control panel open, moves its own brightness slider a step, so the slider shows the change as it happens
     * (the panel only reads the brightness setting when it opens) and the panel sets the brightness itself, as a drag
     * would. False when the panel isn't showing, or its slider can't be set, so the setting is changed instead.
     */
    fun stepBrightness(up: Boolean): Boolean {
        if (busy || find(PANEL) == null) return false
        val slider = find(BRIGHTNESS) ?: return false
        val range = slider.rangeInfo ?: return false
        val step = (range.max - range.min) / BRIGHTNESS_STEPS
        val next = (range.current + if (up) step else -step).coerceIn(range.min, range.max)
        // The slider's bottom is the light off. Reaching it, or leaving it, goes through the panel's own light button,
        // which keeps the level to come back to and shows the light as off or on.
        val off = range.current <= range.min
        if ((!up && !off && next <= range.min) || (up && off)) {
            find(LIGHT)?.let { if (it.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true }
        }
        return slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
            Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, next) })
    }

    /** Back closes the panel; only pressed while the panel is showing, so it never goes back in an app. */
    private fun close() {
        if (find(PANEL) != null) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun find(id: String): AccessibilityNodeInfo? = runCatching {
        service.windows.asSequence()
            .mapNotNull { it.root }
            .filter { it.packageName == SYSTEM_UI }
            .flatMap { it.findAccessibilityNodeInfosByViewId(id).asSequence() }
            .firstOrNull()
    }.getOrNull()

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"
        private const val PANEL = "$SYSTEM_UI:id/controlPanel"
        private const val WARM = "$SYSTEM_UI:id/flashlightWarmButton"
        private const val COLD = "$SYSTEM_UI:id/flashlightColdButton"
        private const val BRIGHTNESS = "$SYSTEM_UI:id/brightnessIndicator"
        /** The light's on and off button beside the slider. */
        private const val LIGHT = "$SYSTEM_UI:id/brightnessButton"
        /** Five steps from dark to full, as the brightness actions take everywhere else. */
        private const val BRIGHTNESS_STEPS = 5f
        private const val WAIT_MS = 150L
        private const val TRIES = 14
        /** Long enough for the panel to show the light came on, so it's clear what happened. */
        private const val CLOSE_MS = 400L
    }
}
