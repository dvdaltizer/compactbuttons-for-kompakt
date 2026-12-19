package app.kompaktkeys

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.mudita.mmd.components.text.TextMMD

/** The name in Mudita's InkApps store, on About and in the documents. Under the icon it's "Buttons". */
const val STORE_NAME = "CompactButtons"
const val SUPPORT_EMAIL = "david@slowpixels.com"

/** The documents About shows in full, shipped inside the app so they read with no connection. */
enum class Document(val title: String, val asset: String) {
    Privacy("Privacy policy", "docs/privacy-policy.md"),
    Terms("Terms of use", "docs/terms-of-use.md"),
    Licences("Open-source licences", "licenses/NOTICES.txt"),
}

/**
 * One of [Document]s, a page at a time. It's running text, so it has no scroll bar and gets the full width; swipes and
 * a screen reader turn its pages.
 */
@Composable
internal fun DocumentPage(doc: Document, back: () -> Unit) {
    val context = LocalContext.current
    val blocks = remember(doc) {
        Doc.parse(runCatching { context.assets.open(doc.asset).bufferedReader().use { it.readText() } }.getOrDefault(""))
    }
    Header(doc.title, onBack = back)
    PagedColumn(Modifier.fillMaxSize(), scrollBar = false) {
        for ((i, b) in blocks.withIndex()) item("b$i") { DocBlock(b) }
    }
}

@Composable
private fun DocBlock(b: Doc.Block) {
    val reading = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, color = Color.Black)
    val text = buildAnnotatedString {
        for ((piece, bold) in Doc.spans(b.text)) if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(piece) } else append(piece)
    }
    when (b) {
        is Doc.Block.Heading -> TextMMD(b.text, style = reading, fontWeight = FontWeight.Bold, fontSize = Type.Label,
            modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 18.dp, bottom = 4.dp))
        is Doc.Block.Note -> Text(text, style = reading.copy(fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 22.sp),
            modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 12.dp, bottom = 6.dp))
        is Doc.Block.Bullet -> Row(Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 4.dp, bottom = 6.dp)) {
            TextMMD("•", style = reading, modifier = Modifier.width(18.dp))
            Text(text, style = reading)
        }
        is Doc.Block.Para -> Text(text, style = reading,
            modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 4.dp, bottom = 8.dp))
    }
}

/**
 * The documents that ship inside the app, cut into blocks to show a page at a time. Written for the two kinds of text
 * they come in: short Markdown (# titles, ## sections, - bullets, **bold**, *a note in italics*) and plain licence
 * text, whose hard-wrapped lines are joined back into paragraphs so they fill the Kompakt's narrow screen. As
 * CompactCamera's Doc.kt.
 */
object Doc {
    sealed class Block {
        abstract val text: String
        data class Heading(override val text: String) : Block()
        data class Para(override val text: String) : Block()
        data class Bullet(override val text: String) : Block()
        /** A line in italics, such as who made it and when it took effect. */
        data class Note(override val text: String) : Block()
    }

    fun parse(source: String): List<Block> {
        val out = mutableListOf<Block>()
        val lines = mutableListOf<String>()
        var bullet = false
        fun flush() {
            if (lines.isEmpty()) return
            val text = lines.joinToString(" ") { it.trim() }.replace(Regex("\\s+"), " ").trim()
            lines.clear()
            if (text.isEmpty()) return
            out += when {
                bullet -> Block.Bullet(text)
                text.length > 2 && text.startsWith("*") && !text.startsWith("**") && text.endsWith("*") -> Block.Note(text.trim('*').trim())
                else -> Block.Para(text)
            }
            bullet = false
        }
        for (raw in source.lines()) {
            val t = raw.trim()
            when {
                t.isEmpty() -> flush()
                // The document's own title: the screen's header says it.
                t.startsWith("# ") -> flush()
                t.startsWith("## ") -> { flush(); out += Block.Heading(t.removePrefix("## ").trim()) }
                // Licence sections, "==== Apache License 2.0 ====".
                t.startsWith("====") && t.endsWith("====") -> { flush(); out += Block.Heading(t.trim('=').trim()) }
                t.startsWith("- ") -> { flush(); bullet = true; lines += t.removePrefix("- ") }
                else -> lines += t
            }
        }
        flush()
        return out
    }

    /** [text] in pieces, each bold or not, from Markdown's **bold**. */
    fun spans(text: String): List<Pair<String, Boolean>> {
        val parts = text.split("**")
        // An odd count of ** leaves the last one as written.
        if (parts.size % 2 == 0) return listOf(text to false)
        return parts.mapIndexedNotNull { i, s -> if (s.isEmpty()) null else s to (i % 2 == 1) }
    }
}

/**
 * Where a tip goes: the Slow Pixels site's one address for it, which sends people on to the author's Ko-fi page. Linking
 * the site's address, never Ko-fi's, lets the destination change in one place (the site's _redirects).
 */
const val COFFEE_URL = "https://www.slowpixels.com/coffee"

/**
 * Buy me a coffee, from About, as in the other Slow Pixels apps. Never shown unless someone opens it. A code to scan
 * with another phone, and the address in plain words. Nothing here can be tapped: people who pressed the button it once
 * had were surprised to land in a web browser. Buttons goes online for nothing and never learns whether anyone tipped.
 */
@Composable
internal fun CoffeePage(back: () -> Unit) {
    Header("Buy me a coffee", onBack = back)
    // One page, no scroll bar: the code takes the room that's left, so it fits at any text size.
    Column(Modifier.fillMaxSize()) {
        TextMMD("$STORE_NAME is free, with no ads or tracking. If it makes your days easier, you can buy me a coffee.",
            style = MaterialTheme.typography.bodyLarge, fontSize = Type.Small, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = Space.Margin, end = Space.Margin, top = 16.dp))
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            QrCode(COFFEE_URL, Modifier.sizeIn(maxWidth = 225.dp, maxHeight = 225.dp).fillMaxSize()
                .semantics { contentDescription = "A code for slowpixels.com/coffee" })
        }
        TextMMD("Scan it with another phone", style = MaterialTheme.typography.bodyLarge, fontSize = Type.Small,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.Margin))
        // Plain words to type elsewhere, never a link.
        TextMMD("slowpixels.com/coffee", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            fontSize = Type.Label, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 48.dp))
    }
}

/** The QR code's modules for [text], true for black, with no quiet zone. Medium error correction, as phones expect. */
internal fun qrModules(text: String): Array<BooleanArray> {
    val m = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } }
}

/**
 * A QR code drawn in whole pixels, black on white with a two-module quiet zone, so every module is the same size and
 * its edges are sharp on E Ink. Drawn once; it never changes.
 */
@Composable
internal fun QrCode(text: String, modifier: Modifier = Modifier) {
    val modules = remember(text) { qrModules(text) }
    Canvas(modifier) {
        val n = modules.size
        val quiet = 2
        val cell = kotlin.math.floor(minOf(size.width, size.height) / (n + 2 * quiet)).coerceAtLeast(1f)
        val side = cell * (n + 2 * quiet)
        val left = kotlin.math.floor((size.width - side) / 2)
        val top = kotlin.math.floor((size.height - side) / 2)
        drawRect(Color.White, Offset(left, top), Size(side, side))
        for (y in 0 until n) for (x in 0 until n) if (modules[y][x]) {
            drawRect(Color.Black, Offset(left + (x + quiet) * cell, top + (y + quiet) * cell), Size(cell, cell))
        }
    }
}
