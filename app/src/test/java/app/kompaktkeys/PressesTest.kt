package app.kompaktkeys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PressesTest {
    /** A clock moved by hand. */
    private class FakeTimer : Timer {
        var now = 0L
        private val pending = mutableListOf<Triple<Long, Int, () -> Unit>>()
        private var next = 0
        override fun after(ms: Long, block: () -> Unit): Any = (next++).also { pending += Triple(now + ms, it, block) }
        override fun cancel(token: Any) { pending.removeAll { it.second == token } }
        fun advance(ms: Long) {
            val until = now + ms
            while (true) {
                val due = pending.filter { it.first <= until }.minByOrNull { it.first } ?: break
                pending.remove(due); now = due.first; due.third()
            }
            now = until
        }
    }

    private val timer = FakeTimer()
    private val set = mutableMapOf<Pair<Input, Gesture>, Action>()
    private val log = mutableListOf<String>()
    private val presses = Presses(timer, { i, g -> set[i to g] ?: Action.None }, { log += it.code.substringBefore(":") }, { log += "plain:${it.label}" })

    private fun tap(input: Input = Input.VolumeUp, holdMs: Long = 50) { presses.onDown(input); timer.advance(holdMs); presses.onUp(input) }

    @Test fun pressWithOnlyHoldSetIsImmediate() {
        set[Input.VolumeUp to Gesture.Hold] = Action.Camera
        tap()
        assertEquals(listOf("plain:Volume up"), log)
    }

    @Test fun pressWaitsForASecondWhenDoubleIsSet() {
        set[Input.VolumeUp to Gesture.Double] = Action.Flashlight(Light.Both)
        tap()
        assertEquals(emptyList<String>(), log)
        timer.advance(Timing.DOUBLE_MS)
        assertEquals(listOf("plain:Volume up"), log)
    }

    @Test fun doublePressRunsTheAction() {
        set[Input.VolumeUp to Gesture.Double] = Action.Flashlight(Light.Both)
        tap(); timer.advance(100); tap()
        timer.advance(1000)
        assertEquals(listOf("flashlight"), log)
    }

    @Test fun doubleWaitsForTripleWhenTripleIsSet() {
        set[Input.VolumeUp to Gesture.Double] = Action.Flashlight(Light.Both)
        set[Input.VolumeUp to Gesture.Triple] = Action.Camera
        tap(); timer.advance(100); tap()
        assertEquals(emptyList<String>(), log)
        timer.advance(Timing.DOUBLE_MS)
        assertEquals(listOf("flashlight"), log)
    }

    @Test fun triplePressRunsTheAction() {
        set[Input.VolumeDown to Gesture.Triple] = Action.Camera
        repeat(3) { tap(Input.VolumeDown); timer.advance(100) }
        timer.advance(1000)
        assertEquals(listOf("camera"), log)
    }

    @Test fun twoPressesWithOnlyTripleSetStepTwice() {
        set[Input.VolumeDown to Gesture.Triple] = Action.Camera
        repeat(2) { tap(Input.VolumeDown); timer.advance(100) }
        timer.advance(1000)
        assertEquals(List(2) { "plain:Volume down" }, log)
    }

    @Test fun holdRunsTheActionOnce() {
        set[Input.VolumeDown to Gesture.Hold] = Action.Camera
        tap(Input.VolumeDown, holdMs = 2000)
        assertEquals(listOf("camera"), log)
    }

    @Test fun holdWithNothingSetRepeatsVolume() {
        set[Input.VolumeUp to Gesture.Double] = Action.Flashlight(Light.Both)
        tap(holdMs = Timing.HOLD_MS + 2 * Presses.REPEAT_MS)
        timer.advance(1000)
        assertEquals(List(3) { "plain:Volume up" }, log)
    }

    @Test fun otherKeyFlushesTheWaitingPress() {
        set[Input.VolumeUp to Gesture.Double] = Action.Flashlight(Light.Both)
        set[Input.VolumeDown to Gesture.Double] = Action.Camera
        tap(Input.VolumeUp); timer.advance(50); tap(Input.VolumeDown)
        timer.advance(1000)
        assertEquals(listOf("plain:Volume up", "plain:Volume down"), log)
    }

    @Test fun bothVolumeKeysTogether() {
        set[Input.BothVolume to Gesture.Press] = Action.Screenshot
        assertTrue(presses.handles(Input.VolumeUp))
        presses.onDown(Input.VolumeUp); timer.advance(40); presses.onDown(Input.VolumeDown)
        timer.advance(100); presses.onUp(Input.VolumeUp); timer.advance(30); presses.onUp(Input.VolumeDown)
        timer.advance(1000)
        assertEquals(listOf("screenshot"), log)
        // Afterwards each key works alone again.
        tap(Input.VolumeUp)
        assertEquals(listOf("screenshot", "plain:Volume up"), log)
    }

    @Test fun bothVolumeKeysHeld() {
        set[Input.BothVolume to Gesture.Hold] = Action.Flashlight(Light.Both)
        presses.onDown(Input.VolumeDown); presses.onDown(Input.VolumeUp)
        timer.advance(Timing.HOLD_MS + 500)
        presses.onUp(Input.VolumeDown); presses.onUp(Input.VolumeUp)
        timer.advance(1000)
        assertEquals(listOf("flashlight"), log)
    }

    @Test fun holdOnBrightnessKeepsStepping() {
        set[Input.VolumeUp to Gesture.Hold] = Action.BrightnessUp
        tap(holdMs = Timing.HOLD_MS + 2 * Presses.STEP_MS)
        timer.advance(1000)
        assertEquals(List(3) { "brightness_up" }, log)
    }

    @Test fun nothingSetMeansKeysAreLeftAlone() {
        assertFalse(presses.handles(Input.VolumeUp))
        assertFalse(presses.handles(Input.Headset))
    }

    @Test fun headsetOffersListeningActionsOnly() {
        assertTrue(Action.forHeadset.none { it is Action.Flashlight || it == Action.Screenshot })
        assertTrue(Action.forButtons.none { it.code in setOf("dnd", "recents", "light_toggle", "panel", "power", "alarm") })
        assertTrue(Action.forHeadset.any { it is Action.OpenApp })
    }

    @Test fun actionsRoundTrip() {
        for (a in Action.forButtons.filter { it !is Action.OpenApp && it !is Action.Call && it !is Action.Flashlight } + Action.players +
            Action.OpenApp("com.mudita.notes") + Action.Call("+15551234")) assertEquals(a, Action.decode(a.code))
        for (light in Light.entries) assertEquals(Action.Flashlight(light), Action.decode(Action.Flashlight(light).code))
        assertEquals(Action.Flashlight(Light.Warm), Action.decode("flashlight:warm"))
        assertEquals(Action.Flashlight(Light.Both), Action.decode("flashlight"))
        // Scroll and Page, taken out in 1.1.1, read as nothing.
        for (code in listOf("scroll_down:fast", "scroll_up:slow", "page_down", "page_up:jump")) assertEquals(Action.None, Action.decode(code))
        assertTrue(Action.forButtons.none { it.code.startsWith("scroll_") || it.code.startsWith("page_down") || it.code.startsWith("page_up") })
        assertEquals(Action.None, Action.decode("app:"))
        assertEquals(Action.None, Action.decode("gone"))
        // Saved when only Clearcast took them.
        assertEquals(Action.Resume, Action.decode("cc:play"))
        assertEquals(Action.SkipAhead, Action.decode("cc:skip_ahead"))
    }

    @Test fun eachPlayerTakesWhatItHas() {
        assertTrue(Action.players.all(PlayerApp.Clearcast::takes))
        // CompactCast's package changed with 1.0.55; its player's class kept the old name.
        assertEquals("app.kompakt.podcasts", PlayerApp.Clearcast.pkg)
        assertEquals("app.clearcast.android.play.PlaybackService", PlayerApp.Clearcast.service)
        assertEquals(listOf(Action.SkipIntro), Action.players.filterNot(PlayerApp.Books::takes))
        assertEquals("app.kompakt.books.play.PlaybackService", PlayerApp.Books.service)
        // White noise has no chapters: only play and the sleep timer reach it.
        assertEquals(listOf(Action.Resume, Action.Sleep15), Action.players.filter(PlayerApp.WhiteNoise::takes))
        assertEquals("app.kompakt.whitenoise.play.PlaybackService", PlayerApp.WhiteNoise.service)
    }

    @Test fun keysMapToInputs() {
        assertEquals(Input.Headset, Input.ofKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(Input.VolumeUp, Input.ofKey(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertEquals(null, Input.ofKey(137))  // the side switch (F7): MuditaOS keeps it for Offline+
    }

    @Test fun aReleaseThatNeverCameDoesNotSwallowTheNextPress() {
        set[Input.VolumeUp to Gesture.Hold] = Action.Lock
        presses.onDown(Input.VolumeUp)
        timer.advance(Timing.HOLD_MS + 100)  // locks: the screen goes off, and the release is never seen
        assertEquals(listOf("lock"), log)
        timer.advance(60_000)
        presses.onFresh(Input.VolumeUp)
        assertFalse(presses.busy(Input.VolumeUp))
        tap(Input.VolumeUp)
        assertEquals(listOf("lock", "plain:Volume up"), log)
    }

    @Test fun bothKeysWhoseReleasesNeverCameStartClean() {
        set[Input.BothVolume to Gesture.Hold] = Action.Lock
        presses.onDown(Input.VolumeUp); presses.onDown(Input.VolumeDown)
        timer.advance(Timing.HOLD_MS + 100)
        assertEquals(listOf("lock"), log)
        presses.onFresh(Input.VolumeDown)
        assertFalse(presses.busy(Input.VolumeUp))
        tap(Input.VolumeDown)
        assertEquals(listOf("lock", "plain:Volume down"), log)
    }

    @Test fun aHeldKeyStopsSteppingWhenTheScreenGoesOff() {
        set[Input.VolumeUp to Gesture.Double] = Action.Camera
        presses.onDown(Input.VolumeUp)
        timer.advance(Timing.HOLD_MS + 2 * Presses.REPEAT_MS)
        assertEquals(List(3) { "plain:Volume up" }, log)
        presses.reset()  // the release never comes
        timer.advance(60_000)
        assertEquals(List(3) { "plain:Volume up" }, log)
    }

    @Test fun brightnessStepsDownToOffAndBackUp() {
        assertEquals(64, Actions.nextBrightness(112, up = false))
        assertEquals(Actions.LIGHT_OFF, Actions.nextBrightness(64, up = false))
        assertEquals(Actions.LIGHT_OFF, Actions.nextBrightness(32, up = false))  // an older version's dimmest
        assertEquals(Actions.LIGHT_OFF, Actions.nextBrightness(Actions.LIGHT_OFF, up = false))
        assertEquals(Actions.LIGHT_OFF, Actions.nextBrightness(0, up = false))  // an older version's lowest
        assertEquals(64, Actions.nextBrightness(Actions.LIGHT_OFF, up = true))
        assertEquals(64, Actions.nextBrightness(0, up = true))
        assertEquals(255, Actions.nextBrightness(255, up = true))
    }
}
