package app.kompaktkeys

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** While the volume slider shows, the volume buttons only change the volume (SliderPass). */
class SliderTest {
    private var showing = false
    private val slider = SliderPass { showing }

    /** A whole press: whether each of its events went straight to Android. */
    private fun press(input: Input = Input.VolumeUp, busy: Boolean = false, repeats: Int = 0): List<Boolean> =
        listOf(slider.passes(input, ACTION_DOWN, fresh = true, busy = busy)) +
            List(repeats) { slider.passes(input, ACTION_DOWN, fresh = false, busy = busy) } +
            slider.passes(input, ACTION_UP, fresh = false, busy = busy)

    @Test fun withoutTheSliderButtonsKeepTheirShortcuts() {
        assertEquals(listOf(false, false), press())
    }

    @Test fun whileTheSliderShowsAPressIsJustVolume() {
        showing = true
        assertEquals(listOf(true, true), press(Input.VolumeUp))
        assertEquals(listOf(true, true, true, true), press(Input.VolumeDown, repeats = 2))  // held: a long volume change
    }

    @Test fun aPressThatStartedWithTheSliderGoesToAndroidToItsRelease() {
        showing = true
        assertTrue(slider.passes(Input.VolumeDown, ACTION_DOWN, fresh = true, busy = false))
        showing = false  // the slider closes while the button is still down
        assertTrue(slider.passes(Input.VolumeDown, ACTION_UP, fresh = false, busy = false))
        assertEquals(listOf(false, false), press(Input.VolumeDown))  // the next press is Buttons' again
    }

    @Test fun aPressAlreadyUnderWayFinishesAsItBegan() {
        showing = true  // the slider came up while Buttons waited for a second press
        assertEquals(listOf(false, false), press(busy = true))
    }

    @Test fun headphonesAreNeverPassed() {
        showing = true
        assertEquals(listOf(false, false), press(Input.Headset))
    }

    @Test fun aReleaseThatNeverCameDoesNotCarryOver() {
        showing = true
        slider.passes(Input.VolumeUp, ACTION_DOWN, fresh = true, busy = false)  // the screen goes off, no release
        showing = false
        assertFalse(slider.passes(Input.VolumeUp, ACTION_DOWN, fresh = true, busy = false))
        showing = true
        slider.passes(Input.VolumeUp, ACTION_DOWN, fresh = true, busy = false)
        slider.reset()
        assertFalse(slider.passes(Input.VolumeUp, ACTION_UP, fresh = false, busy = false))
    }
}
