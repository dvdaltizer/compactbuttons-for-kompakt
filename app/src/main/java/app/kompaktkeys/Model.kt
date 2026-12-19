package app.kompaktkeys

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

/** What the user does with a button: a press, a double or triple press, a hold. */
enum class Gesture(val label: String) {
    Press("Press"), Double("Double press"), Triple("Triple press"), Hold("Hold");

    companion object { fun ofTaps(n: Int) = when (n) { 1 -> Press; 2 -> Double; else -> Triple } }
}

/**
 * A button on the Kompakt that can be given more to do. Its single press is never one of [gestures]: a volume key's press
 * always changes the volume and the headset button's always plays or pauses. (The side switch sends F6/F7 but MuditaOS
 * takes it for Offline+ first, and the power button can't be taken over, so these are all there is.)
 */
sealed class Input(val id: String, val label: String, val gestures: List<Gesture>, val actions: () -> List<Action>) {
    /** A key, by its Android key code. */
    sealed class Key(val code: Int, label: String, actions: () -> List<Action>) :
        Input("key:$code", label, listOf(Gesture.Double, Gesture.Triple, Gesture.Hold), actions)
    data object VolumeUp : Key(KeyEvent.KEYCODE_VOLUME_UP, "Volume up", { Action.forButtons })
    data object VolumeDown : Key(KeyEvent.KEYCODE_VOLUME_DOWN, "Volume down", { Action.forButtons })
    /** The button on wired headphones. AirPods and most Bluetooth earbuds act on their own presses (next track, noise
     *  control) and only send the result, so there's nothing to count there. */
    data object Headset : Key(KeyEvent.KEYCODE_HEADSETHOOK, "Wired headphones", { Action.forHeadset })
    /** Volume up and down pressed together: no usual job, so its press is free to set. */
    data object BothVolume : Input("both", "Both volume buttons", listOf(Gesture.Press, Gesture.Hold), { Action.forButtons })

    /** What a press does with nothing more set, always. */
    val usual get() = when (this) { Headset -> "Play/pause"; BothVolume -> null; else -> "Volume" }

    companion object {
        val all by lazy { listOf(VolumeUp, VolumeDown, BothVolume, Headset) }

        /** The button a key press is, if it's one of these. Headphones send either code for their button. */
        fun ofKey(code: Int): Key? = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeUp
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeDown
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> Headset
            else -> null
        }
    }
}

/** What an action needs before it can work, and the user grants it once. */
enum class Need { WriteSettings, Phone }

/**
 * What a gesture does. Stored as a short code; an app, a number or a light follows a colon. [repeats]: a step
 * (brightness) that keeps stepping while a hold set to it is held. Everything opens MuditaOS's own app or screen, never
 * an Android one underneath it.
 */
sealed class Action(val code: String, val label: String, val need: Need? = null, val repeats: Boolean = false) {
    data object None : Action("none", "Off")

    /**
     * The flashlight. Both LEDs is Android's own torch. Warm or cold alone only Mudita's control panel can choose
     * (MuditaOS keeps that command for system apps), so those open the panel and press its button (see Panel.kt).
     */
    data class Flashlight(val light: Light) : Action(if (light == Light.Both) "flashlight" else "flashlight:${light.code}", "Flashlight")
    data object Camera : Action("camera", "Camera")
    data class OpenApp(val pkg: String) : Action("app:$pkg", "Open app")
    data object PlayPause : Action("playpause", "Play or pause")
    data object Next : Action("next", "Next track")
    data object Previous : Action("previous", "Previous track")
    data object Screenshot : Action("screenshot", "Screenshot")
    data object Lock : Action("lock", "Lock screen")
    /** A full E Ink refresh: black, white, then back (see Refresh.kt). */
    data object RefreshScreen : Action("refresh", "Refresh screen")
    data object BrightnessUp : Action("brightness_up", "Brightness up", Need.WriteSettings, repeats = true)
    data object BrightnessDown : Action("brightness_down", "Brightness down", Need.WriteSettings, repeats = true)
    /** The screen's light fully off, or back on at its level from before, by the control panel's own light button. */
    data object ScreenLight : Action("screen_light", "Screen light on or off")
    /** A sideways swipe, for e-readers that turn pages that way. */
    data object PageNext : Action("page_next", "Next page")
    data object PagePrevious : Action("page_previous", "Previous page")
    data object RingVibrate : Action("ring_vibrate", "Ring or vibrate")
    data class Call(val number: String) : Action("call:$number", "Call a number", Need.Phone)
    data object Bluetooth : Action("bluetooth", "Bluetooth and USB")
    data object Wifi : Action("wifi", "Wi‑Fi")

    /**
     * A command the player carries out itself, in Clearcast (podcasts) or Books (audiobooks): whichever is playing, else
     * the one played last (see Players.kt). Offered only when one that takes it is installed. Its code keeps the "cc:"
     * from when only Clearcast took them, so saved shortcuts still read.
     */
    sealed class Player(val command: String, label: String) : Action("cc:$command", label)
    data object Resume : Player("play", "Resume listening")
    data object SkipBack : Player("skip_back", "Skip back")
    data object SkipAhead : Player("skip_ahead", "Skip ahead")
    data object NextChapter : Player("next_chapter", "Next chapter")
    data object PreviousChapter : Player("previous_chapter", "Previous chapter")
    data object SkipIntro : Player("skip_intro", "Skip intro")
    data object NextSpeed : Player("speed", "Next speed")
    data object Sleep15 : Player("sleep_15", "Sleep in 15 min")
    data object SleepChapter : Player("sleep_chapter", "Sleep after chapter")

    companion object {
        /** Placeholders in lists: the light, the app and the number are picked on screens of their own. */
        val FlashlightAny by lazy { Flashlight(Light.Both) }
        val CallAny by lazy { Call("") }
        val AppAny by lazy { OpenApp("") }

        /** The volume buttons' choices, most wanted first; in each pair, up (or back) above down (or on), as the buttons
         *  sit on the phone (lazy: the objects above need the class first). */
        val forButtons by lazy {
            listOf(FlashlightAny, Camera, RefreshScreen, AppAny, PlayPause, Previous, Next, Screenshot, Lock, BrightnessUp, BrightnessDown,
                ScreenLight, PagePrevious, PageNext, RingVibrate, CallAny, Bluetooth, Wifi)
        }

        /** Wired headphones' choices: what's useful with headphones on. */
        val forHeadset by lazy { listOf(Previous, Next, AppAny) }

        /** The players' own commands, most wanted first. */
        val players by lazy {
            listOf(Resume, SkipBack, SkipAhead, PreviousChapter, NextChapter, SkipIntro, NextSpeed, Sleep15, SleepChapter)
        }

        private val fixed by lazy {
            forButtons.filter { it !is OpenApp && it !is Call && it !is Flashlight } + players
        }

        fun decode(code: String?): Action = when {
            code == null || code == None.code -> None
            code == "flashlight" -> Flashlight(Light.Both)
            code.startsWith("flashlight:") -> Light.entries.firstOrNull { it.code == code.removePrefix("flashlight:") }?.let { Flashlight(it) } ?: None
            code.startsWith("app:") -> code.removePrefix("app:").takeIf { it.isNotBlank() }?.let { OpenApp(it) } ?: None
            code.startsWith("call:") -> code.removePrefix("call:").takeIf { it.isNotBlank() }?.let { Call(it) } ?: None
            else -> fixed.firstOrNull { it.code == code } ?: None
        }
    }
}

/** The Kompakt's flashlight LEDs, as Mudita's control panel offers them. */
enum class Light(val code: String, val label: String) { Warm("warm", "Warm"), Cold("cold", "Cold"), Both("both", "Warm and cold") }

/** How quickly presses must follow each other, and how long a hold is. */
object Timing {
    const val DOUBLE_MS = 300L
    const val HOLD_MS = 550L
}

/**
 * Where a setting applies: everywhere, while something is playing, or in one app. In an app, its own settings come first,
 * then the while-playing ones, then everywhere's; a gesture an app or playing leaves unset does what it does everywhere.
 */
sealed class Layer(val prefix: String) {
    data object Everywhere : Layer("")
    data object Playing : Layer("playing/")
    data class App(val pkg: String) : Layer("app/$pkg/")
}

/** Where a shortcut sits: everywhere, while audio plays or in an app; which button; which press. */
data class Slot(val layer: Layer, val input: Input, val gesture: Gesture)

/** The settings, kept on the phone only (no backup, nothing sent). */
class Mappings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("buttons", Context.MODE_PRIVATE))

    init {
        // A new install starts with three that most people want (shown on the welcome screen); an existing one keeps
        // what it has.
        if (!prefs.contains(SEEDED)) {
            if (prefs.all.isEmpty()) DEFAULTS.forEach { (input, gesture, action) -> set(input, gesture, action) }
            // Set up before there was a welcome: it would describe settings that aren't theirs.
            else prefs.edit().putBoolean(WELCOMED, true).apply()
            prefs.edit().putBoolean(SEEDED, true).apply()
        }
        // An app that changed its package (CompactCast, Nov 27, 2026) keeps its own buttons, and buttons that open it.
        PlayerApp.entries.forEach { app -> app.formerly?.let { movePackage(it, app.pkg) } }
        dropRemoved()
    }

    /**
     * Scroll up and down and Page up and down were taken out in 1.1.1 (the author, Nov 29, 2026: "too buggy"). Shortcuts saved
     * with them go, so no press is left doing nothing, and an app left with no shortcuts of its own leaves the list. Once
     * done, nothing matches, so this does nothing the next time.
     */
    private fun dropRemoved() {
        val all = prefs.all
        val gone = all.filter { (_, v) -> v is String && REMOVED.any { v.startsWith(it) } }.keys
        if (gone.isEmpty() && "place_line" !in all) return
        prefs.edit().apply { gone.forEach(::remove); remove("place_line") }.commit()
        apps = apps.filter { count(Layer.App(it)) > 0 }.toSet()
    }

    /**
     * Moves what's saved for [from] to [to]: its own settings, its place in the lists, and any shortcut that opens it. A
     * setting [to] already has is kept. Once moved, nothing names [from], so this does nothing the next time.
     */
    private fun movePackage(from: String, to: String) {
        val all = prefs.all
        val (oldPrefix, newPrefix) = Layer.App(from).prefix to Layer.App(to).prefix
        val (oldCode, newCode) = Action.OpenApp(from).code to Action.OpenApp(to).code
        val sets = listOf("apps", "left_alone").filter { (all[it] as? Set<*>)?.contains(from) == true }
        if (sets.isEmpty() && all.none { (k, v) -> k.startsWith(oldPrefix) || v == oldCode }) return
        prefs.edit().apply {
            for ((k, v) in all) {
                if (v !is String) continue
                val value = if (v == oldCode) newCode else v
                if (k.startsWith(oldPrefix)) {
                    val moved = newPrefix + k.removePrefix(oldPrefix)
                    if (moved !in all) putString(moved, value)
                    remove(k)
                } else if (v == oldCode) putString(k, newCode)
            }
            for (k in sets) putStringSet(k, prefs.getStringSet(k, emptySet())!! - from + to)
        }.apply()
    }

    /** Whether the welcome screen has been seen. */
    var welcomed: Boolean
        get() = prefs.getBoolean(WELCOMED, false)
        set(value) { prefs.edit().putBoolean(WELCOMED, value).apply() }

    /** What [gesture] on [input] does everywhere. A gesture the input doesn't offer (a single volume press, set by an
     *  older version) is always None, so volume and play/pause are never taken away. */
    operator fun get(input: Input, gesture: Gesture): Action = get(Layer.Everywhere, input, gesture) ?: Action.None

    operator fun set(input: Input, gesture: Gesture, action: Action) = set(Layer.Everywhere, input, gesture, action)

    /** What [layer] sets for [gesture] on [input]; null when it leaves it to the layer below ("As everywhere"). */
    operator fun get(layer: Layer, input: Input, gesture: Gesture): Action? {
        if (gesture !in input.gestures) return Action.None
        val code = prefs.getString(key(layer, input, gesture), null) ?: return if (layer == Layer.Everywhere) Action.None else null
        return Action.decode(code)
    }

    /** Sets what [layer] does; null hands it back to the layer below (everywhere has nothing below, so null means Off). */
    operator fun set(layer: Layer, input: Input, gesture: Gesture, action: Action?) {
        val k = key(layer, input, gesture)
        prefs.edit().apply {
            if (action == null || (layer == Layer.Everywhere && action == Action.None)) remove(k) else putString(k, action.code)
        }.apply()
    }

    /** Every shortcut that's set: everywhere first, then while audio plays, then each app's, in [Input.all] order. */
    fun shortcuts(): List<Pair<Slot, Action>> {
        val layers = listOf(Layer.Everywhere, Layer.Playing) + apps.sorted().map { Layer.App(it) }
        return layers.flatMap { layer ->
            Input.all.flatMap { input ->
                input.gestures.mapNotNull { g ->
                    get(layer, input, g)?.takeIf { layer != Layer.Everywhere || it != Action.None }?.let { Slot(layer, input, g) to it }
                }
            }
        }
    }

    /** Puts [action] on [slot] (null clears it), keeping the list of apps with shortcuts of their own up to date. */
    fun put(slot: Slot, action: Action?) {
        set(slot.layer, slot.input, slot.gesture, action)
        val pkg = (slot.layer as? Layer.App)?.pkg ?: return
        apps = if (action != null) apps + pkg else if (count(slot.layer) == 0) apps - pkg else apps
    }

    /** What a gesture does right now: in [app], while [playing] or not. */
    fun resolve(app: String?, playing: Boolean, input: Input, gesture: Gesture): Action =
        app?.takeIf { it in apps }?.let { get(Layer.App(it), input, gesture) }
            ?: (if (playing) get(Layer.Playing, input, gesture) else null)
            ?: get(input, gesture)

    /** How many gestures [layer] sets itself. */
    fun count(layer: Layer) = Input.all.sumOf { input ->
        input.gestures.count { g -> get(layer, input, g).let { if (layer == Layer.Everywhere) it != Action.None else it != null } }
    }

    /** Apps with their own button settings. */
    var apps: Set<String>
        get() = prefs.getStringSet("apps", emptySet())!!
        set(value) { prefs.edit().putStringSet("apps", value).apply() }

    /** Apps in which the buttons keep their normal job (the camera's shutter, the TV remote's volume). */
    var leftAlone: Set<String>
        get() = prefs.getStringSet("left_alone", null) ?: DEFAULT_LEFT_ALONE
        set(value) { prefs.edit().putStringSet("left_alone", value).apply() }

    /** Takes an app off the list: its own settings go, and the buttons work there as everywhere. */
    fun removeApp(pkg: String) {
        val prefix = Layer.App(pkg).prefix
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith(prefix) }.forEach { remove(it) } }.apply()
        apps = apps - pkg
        leftAlone = leftAlone - pkg
    }

    /** A short buzz when a set gesture runs its action. */
    var vibrate: Boolean
        get() = prefs.getBoolean("vibrate", false)
        set(value) { prefs.edit().putBoolean("vibrate", value).apply() }

    private fun key(layer: Layer, input: Input, gesture: Gesture) = "${layer.prefix}${input.id}.${gesture.name}"

    companion object {
        val DEFAULT_LEFT_ALONE = setOf("com.mudita.camera", "app.kompaktremote")
        /** The saved codes of actions taken out: Scroll (scroll_down:fast…) and Page (page_down, page_up:jump…). */
        private val REMOVED = listOf("scroll_", "page_down", "page_up")
        private const val SEEDED = "seeded"
        private const val WELCOMED = "welcomed"
        /** A new install's settings: hold down for the light, hold up for the camera, both for a refresh. */
        val DEFAULTS by lazy {
            listOf(
                Triple(Input.VolumeDown, Gesture.Hold, Action.Flashlight(Light.Both)),
                Triple(Input.VolumeUp, Gesture.Hold, Action.Camera),
                Triple(Input.BothVolume, Gesture.Press, Action.RefreshScreen),
            )
        }
    }
}
