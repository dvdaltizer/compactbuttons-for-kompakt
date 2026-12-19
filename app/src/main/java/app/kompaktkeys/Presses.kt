package app.kompaktkeys

/** Runs a block later and can take it back: a Handler on the phone, a fake clock in tests. */
interface Timer {
    fun after(ms: Long, block: () -> Unit): Any
    fun cancel(token: Any)
}

/**
 * Tells presses, double and triple presses, holds, and both volume buttons together apart, one key at a time.
 *
 * A press with nothing set does the key's usual job ([plain]), so volume keeps working. A key waits for a further press
 * only as long as a longer run is set for it (a press waits for a double only when a double or triple is set), so a key
 * with only a hold set changes the volume as quickly as ever. With no hold set, holding a volume key repeats its step; a
 * hold set to a step (brightness up) repeats that instead.
 */
class Presses(
    private val timer: Timer,
    private val actionFor: (Input, Gesture) -> Action,
    private val run: (Action) -> Unit,
    private val plain: (Input) -> Unit,
) {
    private var down: Input? = null
    private var taps = 0
    private var held = false
    private var holdToken: Any? = null
    private var waiting: Input? = null
    private var waitToken: Any? = null
    /** Both volume keys went down together: everything until both are up belongs to that. */
    private var chord = false
    private var chordHeld = false
    private val chordDown = mutableSetOf<Input>()

    private fun set(input: Input) = input.gestures.any { actionFor(input, it) != Action.None }
    private val chordSet get() = set(Input.BothVolume)
    private fun isVolume(input: Input) = input == Input.VolumeUp || input == Input.VolumeDown

    /** Whether this class takes over [input]'s presses: when something is set for it, or for both volume keys. */
    fun handles(input: Input) = set(input) || (isVolume(input) && chordSet)

    /** Whether a press of [input] is under way (held, waiting for another press, or part of both keys together). */
    fun busy(input: Input) = down == input || waiting == input || input in chordDown

    /**
     * A new press of [input] (not the key repeating) is about to arrive. If the key is still thought to be down, its
     * release never came, as when the screen goes off under a held button: that press is forgotten, so this one starts
     * clean instead of being taken for a repeat and swallowed.
     */
    fun onFresh(input: Input) { if (down == input || input in chordDown) reset() }

    /**
     * Ends whatever is held, running nothing more: the screen went off, and the releases may never come. Without this a
     * held volume key would go on stepping, with nothing to stop it. A press waiting for a
     * second one is left to finish by itself.
     */
    fun reset() {
        holdToken?.let(timer::cancel)
        holdToken = null
        down = null
        held = false
        chord = false; chordHeld = false
        chordDown.clear()
    }

    private fun maxTaps(input: Input) = when {
        actionFor(input, Gesture.Triple) != Action.None -> 3
        actionFor(input, Gesture.Double) != Action.None -> 2
        else -> 1
    }

    fun onDown(input: Input) {
        if (chord) { chordDown += input; return }
        if (down == input) return  // the key repeating while held
        val other = down
        if (other != null && isVolume(other) && isVolume(input) && chordSet) {
            // The second volume key while the first is still down: both together.
            holdToken?.let(timer::cancel)
            chord = true; chordHeld = false
            chordDown += other; chordDown += input
            down = null
            holdToken = timer.after(Timing.HOLD_MS) {
                chordHeld = true
                actionFor(Input.BothVolume, Gesture.Hold).takeIf { it != Action.None }?.let(run)
            }
            return
        }
        if (waiting != null && waiting != input) flushWaiting()
        holdToken?.let(timer::cancel)  // another key, still held
        down = input
        held = false
        if (waiting == input) {
            waitToken?.let(timer::cancel)
            waiting = null
            taps++
        } else taps = 1
        if (isVolume(input)) chordDown.clear()
        val first = taps == 1
        holdToken = timer.after(Timing.HOLD_MS) {
            if (!first) return@after  // a hold after a press counts as just the press
            held = true
            val hold = actionFor(input, Gesture.Hold)
            when {
                hold.repeats -> repeatAction(input, hold)
                hold != Action.None -> run(hold)
                isVolume(input) -> repeatPlain(input)
                else -> plain(input)
            }
        }
    }

    fun onUp(input: Input) {
        if (chord) {
            chordDown -= input
            if (chordDown.isEmpty()) {
                chord = false
                holdToken?.let(timer::cancel); holdToken = null
                if (!chordHeld) actionFor(Input.BothVolume, Gesture.Press).takeIf { it != Action.None }?.let(run)
            }
            return
        }
        if (down != input) return
        down = null
        holdToken?.let(timer::cancel)
        holdToken = null
        if (held) return
        if (taps >= maxTaps(input)) { fire(input, taps); return }
        waiting = input
        val n = taps
        waitToken = timer.after(Timing.DOUBLE_MS) { waiting = null; fire(input, n) }
    }

    /** [n] presses ended: their action, or the usual job once per press when nothing is set for that many. */
    private fun fire(input: Input, n: Int) {
        val action = actionFor(input, Gesture.ofTaps(n))
        if (action != Action.None) run(action) else repeat(n) { plain(input) }
    }

    private fun repeatPlain(input: Input) {
        if (down != input) return
        plain(input)
        holdToken = timer.after(REPEAT_MS) { repeatPlain(input) }
    }

    /** A step set on a hold (brightness, media volume) keeps stepping while it's held, like volume does. */
    private fun repeatAction(input: Input, action: Action) {
        if (down != input) return
        run(action)
        holdToken = timer.after(STEP_MS) { repeatAction(input, action) }
    }

    private fun flushWaiting() {
        val input = waiting ?: return
        waitToken?.let(timer::cancel)
        waiting = null
        fire(input, taps)
    }

    companion object {
        const val REPEAT_MS = 150L
        /** Slower than volume: each brightness step redraws the E Ink screen. */
        const val STEP_MS = 400L
    }
}
