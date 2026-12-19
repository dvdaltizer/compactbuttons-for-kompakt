package app.kompaktkeys

import android.view.KeyEvent

/**
 * While the volume slider is on screen (after a volume press), the volume buttons only change the volume: no shortcut
 * runs, so a few quick presses to set the volume never count as a double or triple press, and a long one is a long
 * volume change, not a hold. Asked for in an InkApps review of 1.1.1 (December 18, 2026).
 *
 * A press that starts while the slider shows goes to Android whole, down to its release, as if Buttons weren't there.
 * A press already under way here ([busy]: waiting for a second press, say) is left to finish as it began.
 */
class SliderPass(private val showing: () -> Boolean) {
    private val passing = mutableSetOf<Input>()

    /** Whether this key event goes straight to Android. [fresh]: a new press, not the key repeating. */
    fun passes(input: Input, action: Int, fresh: Boolean, busy: Boolean): Boolean {
        if (input != Input.VolumeUp && input != Input.VolumeDown) return false
        // Decided again at every new press, so a release that never came (the screen went off) can't carry over.
        if (action == KeyEvent.ACTION_DOWN && fresh) {
            if (!busy && showing()) passing += input else passing -= input
        }
        if (input !in passing) return false
        if (action == KeyEvent.ACTION_UP) passing -= input
        return true
    }

    /** The screen went off: whatever was held is over. */
    fun reset() = passing.clear()
}
