package app.kompaktkeys

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.ThemeMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD

class MainActivity : ComponentActivity() {
    /** Bumped on every return to the app, so the screens re-read what's been granted in Settings. */
    private val resumes = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mappings = Mappings(applicationContext)
        val start = if (mappings.welcomed) Page.Home else Page.Welcome
        setContent { ThemeMMD { App(mappings, resumes.intValue, listOf(start)) } }
    }

    override fun onResume() { super.onResume(); resumes.intValue++ }
}

internal sealed interface Page {
    data object Welcome : Page
    data object Home : Page
    data object Setup : Page
    /** A shortcut being made or changed, and the lists its rows open. */
    data class Edit(val draft: Draft) : Page
    data class Press(val draft: Draft) : Page
    data class Act(val draft: Draft) : Page
    data class Where(val draft: Draft) : Page
    data class WhereApp(val draft: Draft) : Page
    data class Light(val draft: Draft) : Page
    data class Apps(val draft: Draft) : Page
    data class Call(val draft: Draft) : Page
    data object LeftAlone : Page
    data object About : Page
    /** A document About shows in full: the privacy policy, the terms, the licences. */
    data class Read(val document: Document) : Page
    data object Coffee : Page
}

/**
 * A shortcut being made or changed: which press, what it does, and where. Kept apart until Save, so leaving with ←
 * changes nothing. [original] is where it was, for a change; null for a new one.
 */
internal data class Draft(val original: Slot?, val layer: Layer, val input: Input?, val gesture: Gesture?, val action: Action?) {
    val slot get() = if (input != null && gesture != null) Slot(layer, input, gesture) else null

    companion object {
        val New = Draft(null, Layer.Everywhere, null, null, null)
        fun of(slot: Slot, action: Action) = Draft(slot, slot.layer, slot.input, slot.gesture, action)
    }
}

/** An app in the launcher: what it's called, and its package. */
internal data class App(val label: String, val pkg: String)

/**
 * What the screens read, gathered once per redraw. [version] counts setting changes, so a change redraws the screen in
 * place: rebuilding it instead would lay it out for a moment without its scroll bar, and rows would jump sideways.
 */
private class State(val context: Context, val mappings: Mappings, val apps: List<App>, val asks: AppAsks, val enabled: Boolean,
                    val version: Int) {
    fun granted(need: Need) = Actions.granted(context, need)

    /** Whether the buttons are left alone in [pkg]: picked by the user, or asked for by the app. */
    fun leftAlone(pkg: String) = pkg in mappings.leftAlone || asks.keepsKeys(pkg)
}

/** The app; [start] opens it on another screen (for the layout renders). */
@Composable
internal fun App(mappings: Mappings, resumes: Int, start: List<Page> = listOf(Page.Home)) {
    val context = LocalContext.current
    var stack by remember { mutableStateOf(start) }
    // Settings live in SharedPreferences; this counter redraws the screens after a change.
    var changes by remember { mutableIntStateOf(0) }
    val apps = remember(resumes) { launcherApps(context) }
    // Read again on return, in case an app was updated meanwhile.
    val asks = remember(resumes) { AppAsks(context) }
    val s = State(context, mappings, apps, asks, remember(resumes) { KeyService.enabled(context) }, changes)
    fun go(page: Page) { stack = stack + page }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun changed() { changes++ }
    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changed() }

    /**
     * Back to the shortcut's screen with [draft] changed (past whichever lists were opened from it). An action its press
     * can't take (a flashlight on the headphones) clears the press, to be chosen again from the ones that fit.
     */
    fun update(draft: Draft) {
        val fitted = if (draft.action != null && draft.input != null && draft.gesture != null && !fits(draft.action, draft.input, draft.gesture))
            draft.copy(input = null, gesture = null) else draft
        stack = stack.dropLastWhile { it !is Page.Edit }.dropLast(1) + Page.Edit(fitted)
    }

    /** Saves the shortcut (moving it, if its press or place changed), then asks for what its action needs. */
    fun save(draft: Draft) {
        val slot = draft.slot ?: return
        val action = draft.action ?: return
        draft.original?.takeIf { it != slot }?.let { mappings.put(it, null) }
        mappings.put(slot, action)
        changed()
        stack = listOf(Page.Home)
        val need = action.need ?: return
        if (s.granted(need)) return
        if (need == Need.Phone) askPhone.launch(Manifest.permission.CALL_PHONE)
        else Actions.grantIntent(context, need)?.let { runCatching { context.startActivity(it) } }
    }

    fun delete(draft: Draft) {
        draft.original?.let { mappings.put(it, null) }
        changed()
        stack = listOf(Page.Home)
    }

    BackHandler(enabled = stack.size > 1) { back() }
    Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding()) {
        // A new screen starts fresh (at its first page); a changed setting only redraws the one showing.
        key(stack.last()) { when (val page = stack.last()) {
            Page.Welcome -> WelcomePage(s, onBack = if (stack.size > 1) ::back else null) { setup ->
                mappings.welcomed = true
                stack = if (setup) listOf(Page.Home, Page.Setup) else listOf(Page.Home)
            }
            Page.Home -> HomePage(s, ::go) { mappings.vibrate = it; changed() }
            Page.Setup -> SetupPage(s, ::back)
            is Page.Edit -> EditPage(s, page.draft, ::back, ::go, save = { save(page.draft) }, delete = { delete(page.draft) })
            is Page.Press -> PressPage(s, page.draft, ::back, ::update)
            is Page.Act -> ActionPage(s, page.draft, ::back, ::go, ::update)
            is Page.Where -> WherePage(s, page.draft, ::back, ::go, ::update)
            is Page.WhereApp -> WhereAppPage(s, page.draft, ::back) { update(page.draft.copy(layer = Layer.App(it))) }
            is Page.Light -> LightPage(page.draft.action, ::back) { update(page.draft.copy(action = Action.Flashlight(it))) }
            is Page.Apps -> AppsPage(s, page.draft, ::back) { update(page.draft.copy(action = Action.OpenApp(it))) }
            is Page.Call -> CallPage(page.draft.action, ::back) { update(page.draft.copy(action = Action.Call(it))) }
            Page.LeftAlone -> LeftAlonePage(s, ::back) { pkg, alone ->
                mappings.leftAlone = if (alone) mappings.leftAlone + pkg else mappings.leftAlone - pkg
                changed()
            }
            Page.About -> AboutPage(::back, ::go)
            is Page.Read -> DocumentPage(page.document, ::back)
            Page.Coffee -> CoffeePage(::back)
        } }
    }
}

/**
 * Once, on a new install, a few pages to read: what more the buttons can do, the three shortcuts already set (each with
 * its press drawn) and that they're only a start, what can be set, and some ideas. Then turning on access, which nothing
 * works without. Opened again from About ([onBack] set), ← is the way back, so Start and Not now are left off.
 */
@Composable
private fun WelcomePage(s: State, onBack: (() -> Unit)?, done: (setup: Boolean) -> Unit) {
    Header("Welcome", onBack = onBack)
    Scrolling {
        item { Opening() }
        // Each heading travels with its first row, so a page never ends on a heading alone.
        for ((i, default) in Mappings.DEFAULTS.withIndex()) item {
            val (input, gesture, action) = default
            Column {
                if (i == 0) Heading("Set for you")
                Pictured(input, gesture, pressName(input, gesture), actionName(s, input, gesture, action))
            }
        }
        item { InfoBox("These are just a start. Change them anytime, or add your own with\u00A0+ on the main screen.") }
        for ((i, point) in POINTS.withIndex()) item {
            Column {
                if (i == 0) Heading("Make them yours")
                Point(point.first, point.second)
            }
        }
        for ((i, idea) in IDEAS.withIndex()) item {
            val (input, gesture, does) = idea
            Column {
                if (i == 0) Heading("Ideas")
                Pictured(input, gesture, pressName(input, gesture), does)
            }
        }
        if (onBack == null || !s.enabled) item {
            Column(Modifier.padding(start = Space.Margin, end = Space.Margin, top = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (s.enabled) BigButton("Start", filled = true) { done(false) }
                else {
                    BigButton("Turn on button access", filled = true) { done(true) }
                    if (onBack == null) BigButton("Not now") { done(false) }
                }
            }
        }
    }
}

/**
 * The shortcuts, each read as a sentence: the press in bold, what it does under it ("Double press volume up / Open
 * Claude"), as on the welcome screen.
 * Grouped by where they apply when there's more than everywhere. + adds one. Then the apps left alone, Vibrate, About.
 */
@Composable
private fun HomePage(s: State, go: (Page) -> Unit, vibrate: (Boolean) -> Unit) {
    val shortcuts = s.mappings.shortcuts()
    val grouped = shortcuts.any { it.first.layer != Layer.Everywhere }
    Header("Buttons") { AddButton("New shortcut") { go(Page.Edit(Draft.New)) } }
    Scrolling {
        // Nothing works until access is on: one solid black button, so it can't be missed.
        if (!s.enabled) item {
            Box(Modifier.padding(start = Space.Margin, end = Space.Margin, top = 18.dp, bottom = 10.dp)) {
                BigButton("Turn on button access", filled = true) { go(Page.Setup) }
            }
        }
        if (shortcuts.isEmpty()) item { InfoBox("No shortcuts yet. Tap + to add one.") }
        for ((i, entry) in shortcuts.withIndex()) {
            val (slot, action) = entry
            val first = i == 0 || shortcuts[i - 1].first.layer != slot.layer
            item("${slot.layer}.${slot.input.id}.${slot.gesture}") {
                Column {
                    // A group's heading travels with its first shortcut, so a page never ends on a heading alone.
                    if (grouped && first) Heading(whereName(s, slot.layer))
                    val press = pressName(slot.input, slot.gesture)
                    val needs = action.need?.let(s::granted) == false
                    val does = actionName(s, slot.input, slot.gesture, action)
                    Item(press, if (needs) "$does · Needs setup" else does) {
                        go(Page.Edit(Draft.of(slot, action)))
                    }
                }
            }
        }
        item {
            Column {
                if (shortcuts.isNotEmpty()) Box(Modifier.padding(top = 14.dp))
                Item("Left alone in", leftAloneValue(s)) { go(Page.LeftAlone) }
            }
        }
        item { SwitchRow("Vibrate", s.mappings.vibrate, vibrate) }
        item { Item("About") { go(Page.About) } }
    }
}

/**
 * A shortcut with its press drawn small before it, as App Layout puts an app's icon before its name: the press in bold
 * and what it does under it, the dotted line starting under the words.
 */
@Composable
private fun Pictured(input: Input, gesture: Gesture, press: String, does: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(start = Space.Margin, end = Space.Margin, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PressPicture(input, gesture, PICTURED)
        Column(Modifier.padding(start = 14.dp)) {
            // Balanced, so words too long for one line break evenly ("Double press / volume up"), not before their last word.
            TextMMD(press, style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading), fontWeight = FontWeight.Bold)
            TextMMD(does, style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading))
        }
    }
    Dotted(Modifier.padding(start = Space.Margin + PICTURED + 14.dp, end = Space.Margin))
}

/** Small enough that three shortcuts and their heading fit a page of the welcome screen. */
private val PICTURED = 56.dp

/**
 * The welcome screen's opening, centred as in Mudita's Software Update: four presses drawn side by side (a double, a
 * triple, both held, the headphones), then what they're for, and that a single press is left as it was.
 */
@Composable
private fun Opening() {
    Column(Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 24.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Narrow enough to sit beside the scroll bar.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PressPicture(Input.VolumeUp, Gesture.Double, PICTURED)
            PressPicture(Input.VolumeDown, Gesture.Triple, PICTURED)
            PressPicture(Input.BothVolume, Gesture.Hold, PICTURED)
            PressPicture(Input.Headset, Gesture.Double, PICTURED)
        }
        TextMMD("More than volume", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = 26.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp).semantics { heading() })
        TextMMD("Double press, triple press or hold to open an app, call someone and more.",
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        TextMMD("One press still does what it always did.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp))
    }
}

/** What can be set, in three parts: the presses, the actions, the places. */
private val POINTS = listOf(
    "11 presses" to "Double, triple or hold either volume button or headphones, or press or hold both.",
    "Almost anything" to "Any app, a call, a screenshot, page turns, brightness, Wi‑Fi and more.",
    "Where you want" to "One thing everywhere, another while audio plays, another in an app you choose.",
)

/** Shortcuts to start someone thinking: an app, a person, a press that does something else while audio plays. */
private val IDEAS = listOf(
    Triple(Input.VolumeUp, Gesture.Double, "Open Notes"),
    Triple(Input.VolumeDown, Gesture.Triple, "Call home"),
    Triple(Input.VolumeUp, Gesture.Hold, "Next track, while audio plays"),
    Triple(Input.BothVolume, Gesture.Hold, "Screenshot"),
)

/** A bold line and the words under it, all of them, for reading: nothing to tap, so no ›. */
@Composable
private fun Point(title: String, text: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
        .padding(start = Space.Margin, end = Space.Margin, top = 10.dp, bottom = 10.dp)) {
        TextMMD(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = Type.Label)
        TextMMD(text, style = MaterialTheme.typography.bodyLarge)
    }
    Dotted(Modifier.padding(horizontal = Space.Margin))
}

/** Turning on the accessibility service, one plain step per row. */
@Composable
private fun SetupPage(s: State, back: () -> Unit) {
    Header("Button access", onBack = back)
    Scrolling {
        if (s.enabled) item { Item("Button access", "On", plain = true) }
        else {
            // Said before anyone is sent to Android's screen, as stores ask of apps that use accessibility access.
            item { InfoBox("Buttons uses Android's accessibility access to notice the side buttons. It never reads your messages or what you type, and nothing leaves the phone.") }
            item { Item("1. Open Accessibility in Settings.", plain = true) }
            item { Item("2. Tap Buttons and turn it on.", plain = true) }
            item { Item("3. Come back here.", plain = true) }
            item {
                Box(Modifier.padding(start = Space.Margin, end = Space.Margin, top = 24.dp)) {
                    BigButton("Open Accessibility", filled = true) {
                        runCatching { s.context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    }
                }
            }
        }
    }
}

/**
 * One shortcut, as Mudita's own edit screens are laid out: its press drawn large (the side of the phone, empty until a
 * press is chosen), then three rows, the press first and then what it does (as on the home screen), then where; each
 * opens a plain list. Then Delete (for one that exists) and a black Save.
 */
@Composable
private fun EditPage(s: State, d: Draft, back: () -> Unit, go: (Page) -> Unit, save: () -> Unit, delete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    Header(if (d.original == null) "New shortcut" else "Shortcut", onBack = back)
    Scrolling {
        item {
            // Sized so the whole screen, Save too, fits the phone without a scroll bar.
            Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                PressPicture(d.input, d.gesture, 112.dp)
            }
        }
        item { Item("Press", d.slot?.let { pressName(it.input, it.gesture) } ?: "Choose") { go(Page.Press(d)) } }
        item {
            val value = d.action?.let { a ->
                val name = actionName(s, d.input ?: Input.VolumeUp, d.gesture ?: Gesture.Double, a)
                if (a.need?.let(s::granted) == false) "$name · Needs setup" else name
            }
            Item("Action", value ?: "Choose") { go(Page.Act(d)) }
        }
        item { Item("Where", whereName(s, d.layer)) { go(Page.Where(d)) } }
        item {
            Column(Modifier.padding(start = Space.Margin, end = Space.Margin, top = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (d.original != null) BigButton("Delete") { confirm = true }
                BigButton("Save", filled = true, enabled = d.slot != null && d.action != null, onClick = save)
            }
        }
    }
    }
    // As Mudita's own apps ask before anything is deleted: the action outlined, Cancel black and last.
    val original = d.original
    if (confirm && original != null) Sheet("Delete this shortcut?", pressName(original.input, original.gesture), onDismiss = { confirm = false }) {
        BigButton("Delete", onClick = delete)
        BigButton("Cancel", filled = true) { confirm = false }
    }
    }
}

/**
 * Which press: each button's presses under its name, only those the chosen action can use (headphones take audio
 * actions). A single press isn't offered: it always keeps its usual job. A press already used
 * where this shortcut applies says what it does now.
 */
@Composable
private fun PressPage(s: State, d: Draft, back: () -> Unit, update: (Draft) -> Unit) {
    Header("Press", onBack = back)
    Scrolling {
        item { InfoBox("A single press always keeps its usual job.") }
        for (input in Input.all) {
            val usable = input.gestures.filter { g -> d.action?.let { fits(it, input, g) } ?: true }
            for (g in usable) item("${input.id}.${g.name}") { Column {
                if (g == usable.first()) Heading(input.label)
                val here = Slot(d.layer, input, g)
                val now = s.mappings[d.layer, input, g]?.takeIf { it != Action.None && here != d.original }
                Choice(g.label, now?.let { "In use: ${actionName(s, input, g, it)}" }, selected = d.input == input && d.gesture == g) {
                    update(d.copy(input = input, gesture = g))
                }
            } }
        }
    }
}

/**
 * What it does: the button's choices, most wanted first. The players' own commands (CompactCast's, CompactBooks' and
 * White noise's), when one is installed, come first where they're most likely wanted (headphones, while audio plays,
 * in one of those apps) and last
 * elsewhere. Flashlight, Open app and Call a number each ask one more thing on a list of their own.
 */
@Composable
private fun ActionPage(s: State, d: Draft, back: () -> Unit, go: (Page) -> Unit, update: (Draft) -> Unit) {
    val input = d.input ?: Input.VolumeUp
    val current = d.action
    fun detail(action: Action) = if (action.need?.let(s::granted) == false) "Needs setup" else null
    // What the press can do; with no press chosen yet, everything (the press list then offers only the ones that fit).
    val general = Input.VolumeUp.actions().filter { a ->
        Actions.available(s.context, a) && (d.input == null || d.gesture == null || fits(a, d.input, d.gesture))
    }
    val players = Action.players.filter { Actions.available(s.context, it) }
    val playersFirst = input == Input.Headset || d.layer == Layer.Playing || PlayerApp.of((d.layer as? Layer.App)?.pkg) != null
    val groups = when {
        players.isEmpty() -> listOf("" to general)
        playersFirst -> listOf("Listening" to players, "More" to general)
        else -> listOf("" to general, "Listening" to players)
    }
    Header("Action", onBack = back)
    Scrolling {
        for ((heading, actions) in groups) for (action in actions) item(action.code) {
            Column {
                if (heading.isNotEmpty() && action == actions.first()) Heading(heading)
                when (action) {
                    is Action.Flashlight -> Choice("Flashlight", (current as? Action.Flashlight)?.light?.label,
                        selected = current is Action.Flashlight) { go(Page.Light(d)) }
                    is Action.OpenApp -> Choice("Open app", (current as? Action.OpenApp)?.let { appName(s, it.pkg) },
                        selected = current is Action.OpenApp) { go(Page.Apps(d)) }
                    is Action.Call -> {
                        val call = current as? Action.Call
                        Choice("Call a number", call?.let { detail(it) ?: it.number } ?: detail(action), selected = call != null) { go(Page.Call(d)) }
                    }
                    else -> Choice(action.label, detail(action), selected = action == current) { update(d.copy(action = action)) }
                }
            }
        }
    }
}

/** Where it applies: everywhere, only while audio plays, or only in one app (which then comes first). */
@Composable
private fun WherePage(s: State, d: Draft, back: () -> Unit, go: (Page) -> Unit, update: (Draft) -> Unit) {
    Header("Where", onBack = back)
    Scrolling {
        item { InfoBox("These take over from an everywhere shortcut on the same press.") }
        item { Choice("Everywhere", selected = d.layer == Layer.Everywhere) { update(d.copy(layer = Layer.Everywhere)) } }
        item { Choice("While audio plays", selected = d.layer == Layer.Playing) { update(d.copy(layer = Layer.Playing)) } }
        item {
            val app = (d.layer as? Layer.App)?.pkg
            Choice("In an app", app?.let { appName(s, it) }, selected = app != null) { go(Page.WhereApp(d)) }
        }
    }
}

/** Which app: reading and listening apps first, then the rest. */
@Composable
private fun WhereAppPage(s: State, d: Draft, back: () -> Unit, choose: (String) -> Unit) {
    val byPkg = s.apps.associateBy { it.pkg }
    val suggested = (READING + LISTENING).mapNotNull { byPkg[it] }
    val rest = s.apps.filter { it !in suggested }
    val chosen = (d.layer as? Layer.App)?.pkg
    Header("In an app", onBack = back)
    Scrolling {
        for ((i, app) in suggested.withIndex()) item("s:${app.pkg}") {
            Column {
                if (i == 0) Heading("Suggested")
                Choice(app.label, selected = chosen == app.pkg) { choose(app.pkg) }
            }
        }
        for ((i, app) in rest.withIndex()) item(app.pkg) {
            Column {
                if (i == 0 && suggested.isNotEmpty()) Heading("All apps")
                Choice(app.label, selected = chosen == app.pkg) { choose(app.pkg) }
            }
        }
    }
}

/** The flashlight's light. Warm or cold alone opens Mudita's control panel for a moment to press its button. */
@Composable
private fun LightPage(current: Action?, back: () -> Unit, choose: (Light) -> Unit) {
    val now = (current as? Action.Flashlight)?.light
    Header("Flashlight", onBack = back)
    Scrolling {
        item { InfoBox("Warm or cold opens the control panel for a moment.") }
        items(Light.entries, key = { it.name }) { light -> Choice(light.label, selected = light == now) { choose(light) } }
    }
}

/** Apps to open: the likeliest for this press first (listening apps for headphones and while audio plays), then all. */
@Composable
private fun AppsPage(s: State, d: Draft, back: () -> Unit, choose: (String) -> Unit) {
    val suggested = remember(d) { suggestedApps(s, if (d.layer == Layer.Playing) Input.Headset else d.input ?: Input.VolumeUp) }
    val rest = s.apps.filter { it !in suggested }
    val chosen = (d.action as? Action.OpenApp)?.pkg
    Header("Open app", onBack = back)
    Scrolling {
        for ((i, app) in suggested.withIndex()) item("s:${app.pkg}") {
            Column {
                if (i == 0) Heading("Suggested")
                Choice(app.label, selected = chosen == app.pkg) { choose(app.pkg) }
            }
        }
        for ((i, app) in rest.withIndex()) item(app.pkg) {
            Column {
                if (i == 0 && suggested.isNotEmpty()) Heading("All apps")
                Choice(app.label, selected = chosen == app.pkg) { choose(app.pkg) }
            }
        }
    }
}

/** The number to call: the field and its Save at the top, so they stay above the keyboard. */
@Composable
private fun CallPage(current: Action?, back: () -> Unit, save: (String) -> Unit) {
    var number by remember { mutableStateOf((current as? Action.Call)?.number ?: "") }
    val clean = number.filter { it.isDigit() || it in "+*#" }
    Header("Call a number", onBack = back)
    Column(Modifier.padding(horizontal = Space.Margin, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        TextFieldMMD(value = number, onValueChange = { number = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { TextMMD("Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        BigButton("Done", filled = true, enabled = clean.isNotEmpty()) { save(clean) }
    }
}

/**
 * Apps where the buttons work as usual (Camera's shutter, TV Remote's volume), as Mudita's App Layout lists apps: a
 * switch beside each. The ones left alone come first, in the order they were when the screen opened, so a row never
 * moves under a finger. An app that keeps the buttons for itself (Books, for its pages) is always on, and says so.
 */
@Composable
private fun LeftAlonePage(s: State, back: () -> Unit, set: (String, Boolean) -> Unit) {
    val ordered = remember(s.apps) { s.apps.filter { s.leftAlone(it.pkg) } + s.apps.filter { !s.leftAlone(it.pkg) } }
    Header("Left alone in", onBack = back)
    Scrolling {
        item { InfoBox("The buttons work as usual in these apps.") }
        items(ordered, key = { it.pkg }) { app ->
            if (s.asks.keepsKeys(app.pkg)) SwitchRow(app.label, checked = true, onChange = {}, detail = "Uses the buttons itself", enabled = false)
            else SwitchRow(app.label, app.pkg in s.mappings.leftAlone, onChange = { set(app.pkg, it) })
        }
    }
}

/**
 * The app's name in the store and its version, who made it and how to ask a question, what it keeps private, the
 * welcome screen to read again (kept here so Home stays one page), the privacy policy, terms and licences in full
 * (readable with no connection), a tip, and the credits.
 */
@Composable
private fun AboutPage(back: () -> Unit, go: (Page) -> Unit) {
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?" }
    Header("About", onBack = back)
    Scrolling {
        item { Item("App", STORE_NAME, plain = true) }
        item { Item("Version", version, plain = true) }
        item { Item("Made by", "Slow Pixels (David Altizer)", plain = true) }
        item { Item("Questions", SUPPORT_EMAIL, plain = true) }
        item { Item("Privacy", "No internet, no account. Shortcuts stay on this phone.", plain = true) }
        item { Item("Welcome screen") { go(Page.Welcome) } }
        for (document in Document.entries) item(document.name) { Item(document.title) { go(Page.Read(document)) } }
        item { Item("Buy me a coffee") { go(Page.Coffee) } }
        // One block, so a page turn never splits the credits.
        item { Credits() }
    }
}

/** A press in words: "Hold volume down", "Press both volume buttons", "Double press headphones". */
private fun pressName(input: Input, gesture: Gesture) = when (input) {
    Input.BothVolume -> "${gesture.label} both volume buttons"
    Input.Headset -> "${gesture.label} headphones"
    else -> "${gesture.label} ${input.label.lowercase()}"
}

/** Where a shortcut applies, in words. */
private fun whereName(s: State, layer: Layer) = when (layer) {
    Layer.Everywhere -> "Everywhere"
    Layer.Playing -> "While audio plays"
    // An app taken off the phone keeps its shortcuts (they work again if it comes back), listed so they can be deleted.
    is Layer.App -> appLabel(s, layer.pkg)?.let { "In $it" } ?: "In a removed app"
}

/** Whether [action] can stay when the press changes to [input]'s [gesture] (headphones take only their own list). */
private fun fits(action: Action, input: Input, gesture: Gesture): Boolean {
    if (action is Action.Player) return true
    return input.actions().any { it::class == action::class }
}

private fun actionName(s: State, input: Input, gesture: Gesture, action: Action) = when (action) {
    Action.None -> "Nothing extra"
    is Action.Flashlight -> when (action.light) { Light.Warm -> "Warm flashlight"; Light.Cold -> "Cold flashlight"; Light.Both -> "Flashlight" }
    is Action.OpenApp -> appLabel(s, action.pkg)?.let { "Open $it" } ?: "Open app · Not installed"
    is Action.Call -> "Call ${action.number}"
    else -> action.label
}

/**
 * The apps left alone on this phone, by name: those picked (Camera and TV Remote start on the list; any not installed
 * are left out) and those that keep the buttons for themselves.
 */
private fun leftAloneValue(s: State): String {
    val picked = s.mappings.leftAlone.filter { pkg -> runCatching { s.context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess }
    val names = (picked + s.apps.map { it.pkg }.filter(s.asks::keepsKeys)).distinct().map { appName(s, it) }.sorted()
    return if (names.isEmpty()) "None" else names.joinToString(", ")
}

private fun launcherApps(context: Context): List<App> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher, 0)
        .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != context.packageName && !it.label.all { c -> c.isDigit() || c.isWhitespace() } }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

/** An app's name; null once it's no longer on the phone. */
private fun appLabel(s: State, pkg: String) =
    s.apps.firstOrNull { it.pkg == pkg }?.label
        ?: runCatching { s.context.packageManager.getApplicationInfo(pkg, 0).loadLabel(s.context.packageManager).toString() }.getOrNull()

/** An app's name as a row's value, where "Not installed" reads by itself. */
private fun appName(s: State, pkg: String) = appLabel(s, pkg) ?: "Not installed"

private fun suggestedApps(s: State, input: Input): List<App> {
    val byPkg = s.apps.associateBy { it.pkg }
    if (input != Input.Headset) return EVERYDAY.mapNotNull { byPkg[it] }
    // Any app that takes media buttons is a listening app too.
    val media = s.context.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON), 0).map { it.activityInfo.packageName }
    return (LISTENING + media).distinct().mapNotNull { byPkg[it] }
}

/** Everyday apps people put on a button, by package, in order. */
private val EVERYDAY = listOf("com.mudita.notes", "com.mudita.voicerecorder", "com.mudita.messages", "com.mudita.dial",
    "com.mudita.alarm", "com.mudita.calc", "com.mudita.contacts", "com.mudita.calendar", "com.mudita.maps", "com.mudita.ereader")
/** Apps for reading, where page turns on a button make sense. */
private val READING = listOf("com.mudita.ereader", "com.amazon.kindle", "org.koreader.launcher", "com.sirma.mobile.bible.android")
/** Apps for listening, suggested first for the headphones and while playing audio. */
private val LISTENING = listOf("app.kompakt.podcasts", "de.ph1b.audiobook", "com.mudita.audio.player", "com.android.fmradio",
    "com.mudita.meditation")
