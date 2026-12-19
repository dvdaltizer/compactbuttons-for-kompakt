package app.kompaktkeys

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.ThemeMMD
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.text.TextMMD

// The pieces every screen is built from, measured against MuditaOS's own apps (see Space.kt).

@Composable
internal fun Credits() {
    Column(Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 22.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        TextMMD("Made with love for the Mudita Kompakt", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        TextMMD("by David Altizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp))
        Box(Modifier.padding(vertical = 16.dp).width(48.dp).height(1.dp).background(Color.Black))
        TextMMD("“Seek and you will find;\nknock and the door\nwill be opened to you.”", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        TextMMD("Luke 11:9", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp))
        TextMMD("2026", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
    }
}

/** The header, as in Mudita's own apps: a bold title, plain icons on the right, and a thick rule underneath. */
@Composable
internal fun Header(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    // Above the list beside it (zIndex), so a screen reader never finds a row hanging past the page's top on ←.
    Row(Modifier.zIndex(1f).fillMaxWidth().height(Space.Row).padding(start = if (onBack != null) 0.dp else Space.Margin, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) BackSlot(onBack)
        TextMMD(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = Type.Title, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
        actions()
    }
    Box(Modifier.zIndex(1f).fillMaxWidth().height(Space.Rule).background(Color.Black))
}

/** MuditaOS's ←, 64 dp wide so the title starts where Mudita's does; nothing shows while it's pressed. */
@Composable
internal fun BackSlot(onBack: () -> Unit) {
    Box(Modifier.width(Space.IconColumn).fillMaxHeight()
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onBack)
        .semantics { contentDescription = "Back" }, contentAlignment = Alignment.CenterStart) {
        // A long, thin arrow (35 × 31 px, 3 px lines), 25 px from the edge.
        Canvas(Modifier.padding(start = 19.dp).size(width = 26.dp, height = 23.dp)) {
            val w = 2.25.dp.toPx()
            val mid = size.height / 2
            drawLine(Color.Black, Offset(w / 2, mid), Offset(size.width, mid), w, StrokeCap.Square)
            drawLine(Color.Black, Offset(w / 2, mid), Offset(mid, w / 2), w, StrokeCap.Square)
            drawLine(Color.Black, Offset(w / 2, mid), Offset(mid, size.height - w / 2), w, StrokeCap.Square)
        }
    }
}

/** The dotted line Mudita's lists use between rows: one pixel high, short dots, slightly wider gaps. */
@Composable
internal fun Dotted(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(Color(0xFF444444), Offset(0f, 0.5f), Offset(size.width, 0.5f),
            strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 3f)))
    }
}

@Composable
internal fun Heading(text: String) {
    TextMMD(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = Type.Label,
        modifier = Modifier.padding(start = Space.Margin, end = Space.Margin, top = Space.Section, bottom = 2.dp).semantics { heading() })
}

/**
 * A row as in Mudita's Settings: with a value, a bold title and the value under it ("Wi‑Fi / JesusIsKing"); without, a
 * plain title. A ">" when it opens something. [plain] marks a read-only row (a setup step): no ">", regular weight.
 */
@Composable
internal fun Item(label: String, value: String? = null, plain: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.Row)
        .then(if (onClick != null) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
            role = Role.Button, onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) {}
        .padding(start = Space.Margin, end = Space.Margin, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            TextMMD(label, style = MaterialTheme.typography.titleMedium, fontSize = Type.Label,
                fontWeight = if (value != null && !plain) FontWeight.Bold else FontWeight.Normal)
            if (value != null) TextMMD(value, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) Chevron()
    }
    Dotted(Modifier.padding(horizontal = Space.Margin))
}

/**
 * A setting that's on or off, with Mudita's switch. The whole row is the switch: one stop for a screen reader, named by
 * its label. One that can't be changed ([enabled] false) says why in [detail]; its switch is drawn as it is, never faded
 * (Mudita's E Ink rules have no grey disabled look).
 */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.Row)
        .toggleable(checked, enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null,
            role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = Space.Margin), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            TextMMD(label, style = MaterialTheme.typography.titleMedium, fontSize = Type.Label)
            if (detail != null) TextMMD(detail, style = MaterialTheme.typography.labelMedium, fontSize = Type.Small)
        }
        // Only a picture: the row takes the taps.
        com.mudita.mmd.components.switcher.SwitchMMD(checked = checked, onCheckedChange = null)
    }
    Dotted(Modifier.padding(horizontal = Space.Margin))
}

/** Mudita's ">" on a row that opens a screen: a thin chevron. */
@Composable
internal fun Chevron() {
    Canvas(Modifier.padding(start = 12.dp).size(width = 9.dp, height = 16.dp)) {
        val w = 1.9.dp.toPx()
        drawLine(Color.Black, Offset(w, w), Offset(size.width - w, size.height / 2), w, StrokeCap.Round)
        drawLine(Color.Black, Offset(size.width - w, size.height / 2), Offset(w, size.height - w), w, StrokeCap.Round)
    }
}

/**
 * Mudita's info note (App Layout's "Hide apps using the switches…"): a dashed box, ⓘ at the start of the first line and
 * the text wrapping under it, with room around it.
 */
@Composable
internal fun InfoBox(text: String) {
    val info = "info"
    val line = androidx.compose.ui.text.buildAnnotatedString {
        appendInlineContent(info, "(i)")
        append("  ")
        append(text)
    }
    val icon = mapOf(info to androidx.compose.foundation.text.InlineTextContent(
        androidx.compose.ui.text.Placeholder(17.sp, 17.sp, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 1.6.dp.toPx()
            drawCircle(Color.Black, radius = size.minDimension / 2 - w / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            drawCircle(Color.Black, radius = w * 0.8f, center = Offset(size.width / 2, size.height * 0.3f))
            drawLine(Color.Black, Offset(size.width / 2, size.height * 0.45f), Offset(size.width / 2, size.height * 0.74f), w)
        }
    })
    Box(Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 18.dp, bottom = 10.dp)
        .drawBehind {
            drawRoundRect(Color.Black, cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        }
        .padding(horizontal = 12.dp, vertical = 10.dp)) {
        androidx.compose.material3.Text(line, inlineContent = icon, style = MaterialTheme.typography.bodyLarge, color = Color.Black)
    }
}

/**
 * Mudita's full-width button (Notes' "Create new" sheet): a rounded outline, or solid black with white letters for the
 * one action that matters most on the screen. Bold label, centred; no pressed look, as in Mudita's own apps. One that
 * can't be used yet is white with a dotted outline: Mudita's E Ink rules have no grey or faded disabled look.
 */
@Composable
internal fun BigButton(label: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val solid = filled && enabled
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .clip(shape)
        .background(if (solid) Color.Black else Color.White)
        .outline(enabled, 2.25.dp, shape)
        .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        TextMMD(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontSize = Type.Label,
            color = if (solid) Color.White else Color.Black, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

/**
 * A button's outline: solid while it can be used, dotted (pure black dots, short gaps) while it can't, as CompactClock
 * draws them. Mudita's E Ink guidelines rule out grey and low-contrast disabled states.
 */
internal fun Modifier.outline(enabled: Boolean, width: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape): Modifier =
    if (enabled) border(width, Color.Black, shape)
    else drawBehind {
        val w = width.toPx()
        val o = shape.createOutline(androidx.compose.ui.geometry.Size(size.width - w, size.height - w), layoutDirection, this)
        translate(w / 2, w / 2) {
            drawOutline(o, Color.Black, style = androidx.compose.ui.graphics.drawscope.Stroke(w,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(w, w * 1.4f))))
        }
    }

/**
 * A sheet over the bottom of the screen, as Notes' "Create new": a thick black rule, a bold title in the middle, an
 * optional line, then its buttons one under another, Cancel (black) last. Tapping above it, or Back, closes it.
 */
@Composable
internal fun Sheet(title: String, line: String? = null, onDismiss: () -> Unit, buttons: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .semantics { contentDescription = "Close" })
        // Taps on the sheet itself stay on it (they'd close it otherwise), without making it a button to a screen reader.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.White)
            .pointerInput(Unit) { detectTapGestures { } }) {
            Box(Modifier.fillMaxWidth().height(Space.Rule).background(Color.Black))
            TextMMD(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, fontSize = Type.Title,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 28.dp).semantics { heading() })
            if (line != null) TextMMD(line, style = MaterialTheme.typography.bodyLarge, fontSize = Type.Label, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 6.dp))
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { buttons() }
        }
    }
}

/** One line of fixed height for a short message, so a message never moves anything. */
@Composable
internal fun StatusLine(text: String) {
    Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = Space.Margin), contentAlignment = Alignment.Center) {
        if (text.isNotEmpty()) TextMMD(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
    }
}

/** Mudita's add button (Notes' header): a black rounded square with a white "+", in a 48 dp target. */
@Composable
internal fun AddButton(description: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(34.dp)) {
            drawRoundRect(Color.Black, cornerRadius = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()))
            val w = 2.6.dp.toPx()
            val c = size.width / 2
            val arm = size.width * 0.27f
            drawLine(Color.White, Offset(c - arm, c), Offset(c + arm, c), w, StrokeCap.Square)
            drawLine(Color.White, Offset(c, c - arm), Offset(c, c + arm), w, StrokeCap.Square)
        }
    }
}


/**
 * A radio row, as Mudita's System Language list: the round button on the 16 dp margin, the label at 80 px, the dotted
 * line from 76 px under the label. The row is the control, so a screen reader says the label and whether it's chosen.
 */
@Composable
internal fun Choice(label: String, detail: String? = null, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.Row)
        .selectable(selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(Space.ChoiceText).padding(start = Space.Margin), contentAlignment = Alignment.CenterStart) {
            Radio(selected)
        }
        Column(Modifier.padding(vertical = 8.dp, horizontal = 0.dp).padding(end = Space.Margin), verticalArrangement = Arrangement.Center) {
            TextMMD(label, style = MaterialTheme.typography.titleMedium, fontSize = Type.Label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            if (detail != null) TextMMD(detail, style = MaterialTheme.typography.labelMedium, fontSize = Type.Small)
        }
    }
    Dotted(Modifier.padding(start = Space.ChoiceDivider, end = Space.Margin))
}

/** Mudita's radio circle, at its size there (35 px across, 3 px line, a 19 px dot when chosen): MMD's is smaller. */
@Composable
internal fun Radio(selected: Boolean) {
    Canvas(Modifier.size(26.dp)) {
        val line = 2.25.dp.toPx()
        drawCircle(Color.Black, radius = size.minDimension / 2 - line / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
        if (selected) drawCircle(Color.Black, radius = size.minDimension * 0.27f)
    }
}

/** A list that turns a page per swipe, with Mudita's scroll bar when it runs over a page (see Paging.kt). */
@Composable
internal fun Scrolling(content: PagedScope.() -> Unit) = PagedColumn(Modifier.fillMaxSize(), content = content)
