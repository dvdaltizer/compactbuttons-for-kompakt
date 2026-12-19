package app.kompaktkeys

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Spacing measured from MuditaOS's own apps (1 dp = 1.33 px on the Kompakt), as in CompactCast's Space.kt. */
object Space {
    /** Room after the scroll bar, so its track is centred 442 px across. */
    val GutterEnd = 4.dp
    /** Side margins (22 px). */
    val Margin = 16.dp
    /** The header row, and a one-line list row divider to divider (85 px). */
    val Row = 64.dp
    /** The header's thick rule. */
    val Rule = 3.dp
    /** Text inside a row, above and below. */
    val RowPad = 14.dp
    /** The ← slot: a title after it starts 85 px in. */
    val IconColumn = 64.dp
    /** A choice row's label after its round button, as in Mudita's System Language list (80 px). */
    val ChoiceText = 60.dp
    /** Where a choice row's dotted line starts there (76 px). */
    val ChoiceDivider = 57.dp
    /** White space above a section's heading, as above Storage's "Phone" and "SD Card". */
    val Section = 28.dp
}

/** Text sizes measured from Mudita's App Layout: list rows 22 sp (MMD's titleMedium is a pixel short), titles 26 sp. */
object Type {
    val Label = 22.sp
    val Title = 26.sp
    /** A detail line under a row's label. */
    val Small = 18.sp
}
