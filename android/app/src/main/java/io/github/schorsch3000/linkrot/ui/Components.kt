package io.github.schorsch3000.linkrot.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.github.schorsch3000.linkrot.model.FileKind
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private val pathCache = HashMap<String, Path>()

private fun svgPath(d: String): Path = pathCache.getOrPut(d) { PathParser().parsePathString(d).toPath() }

/** Draws SVG path data of a 24x24 box (like the icons of the web pages) into the whole canvas. */
private fun DrawScope.icon24(block: DrawScope.(unit: Float) -> Unit) {
    val unit = size.minDimension / 24f
    scale(unit, unit, pivot = Offset.Zero) { block(unit) }
}

/** The chain of the logo, broken, with three spores (the CHAIN of Page.php). */
@Composable
fun ChainMark(modifier: Modifier = Modifier) {
    val c = Linkrot.colors
    Canvas(modifier.size(width = 28.dp, height = 24.dp)) {
        val unit = size.height / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round)
            drawPath(svgPath("M10 7H6a5 5 0 0 0 0 10h4"), c.muted, style = stroke)
            drawPath(svgPath("M18 7h4a5 5 0 0 1 0 10h-4"), c.muted, style = stroke)
            drawCircle(c.rotA, radius = 1f, center = Offset(14f, 4f))
            drawCircle(c.rotA, radius = .8f, center = Offset(12.5f, 20f))
            drawCircle(c.rotA, radius = 1.1f, center = Offset(15.5f, 21f))
        }
    }
}

/** "linkrot" with the logo, "rot" in the green-to-ochre gradient with its wavy underline. */
@Composable
fun Brand(modifier: Modifier = Modifier) {
    val c = Linkrot.colors
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = "linkrot" }, verticalAlignment = Alignment.CenterVertically) {
        ChainMark()
        Spacer(Modifier.width(10.dp))
        val style = TextStyle(fontSize = 25.6.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Text("link", style = style, color = c.fg)
        Box {
            Text(
                "rot",
                style = style.copy(brush = Brush.horizontalGradient(listOf(c.rotA, c.rotB))),
                modifier = Modifier.drawBehind {
                    // text-decoration: underline wavy var(--rot-b) 1px
                    val y = size.height * .9f
                    val wave = Path()
                    val step = 1.5.dp.toPx()
                    var x = 0f
                    wave.moveTo(0f, y)
                    while (x <= size.width) {
                        wave.lineTo(x, y + sin(x / (3 * step) * PI).toFloat() * step)
                        x += 1f
                    }
                    drawPath(wave, c.rotB, style = Stroke(width = 1.dp.toPx()))
                },
            )
        }
    }
}

/** The .card of the web pages: white (or dark) on the page, a thin line, round corners and a soft shadow. */
@Composable
fun LinkrotCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 28.dp), content: @Composable ColumnScope.() -> Unit) {
    val c = Linkrot.colors
    Surface(
        modifier = modifier.shadow(6.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(alpha = .05f), spotColor = Color.Black.copy(alpha = .08f)),
        shape = RoundedCornerShape(16.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.line),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** The icon of a file as on its download page: a page with a folded corner and the glyph of its kind, in its hue. */
@Composable
fun FileIcon(kind: FileKind, modifier: Modifier = Modifier, size: Dp = 72.dp) {
    val c = Linkrot.colors
    val fg = c.iconFg(kind.hue)
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * .245f)).background(c.iconBg(kind.hue)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * .72f)) {
            icon24 {
                val stroke = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(svgPath("M6 2.75h7.5L19.25 8.5v12.75H6z"), fg, style = stroke)
                drawPath(svgPath("M13.5 2.75V8.5h5.75"), fg, style = stroke)
                for (part in kind.glyph) {
                    translate(part.translateX, part.translateY) {
                        scale(part.scale, part.scale, pivot = Offset.Zero) {
                            val path = svgPath(part.path)
                            if (part.fill) drawPath(path, fg, style = Fill)
                            if (part.stroke) {
                                drawPath(
                                    path, fg,
                                    style = Stroke(
                                        width = 1.5f / part.scale, cap = StrokeCap.Round, join = StrokeJoin.Round,
                                        pathEffect = part.dash?.let { PathEffect.dashPathEffect(it) },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The extension next to the size: ".pdf" in a small bordered box. */
@Composable
fun ExtensionBadge(extension: String) {
    val c = Linkrot.colors
    Text(
        ".$extension",
        fontFamily = Mono,
        fontSize = 12.8.sp,
        color = c.fg,
        modifier = Modifier.border(1.dp, c.line, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp),
    )
}

/** The green .button of the pages. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Linkrot.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(11.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

/** The .button.alt: card coloured with a line. */
@Composable
fun AltButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Color.Unspecified) {
    val c = Linkrot.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, c.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.card, contentColor = if (color == Color.Unspecified) c.fg else color),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

/** A line of monospace text in the .box of the pages, scrolling on its own, with a copy button on the right. */
@Composable
fun CopyBox(text: String, onCopy: () -> Unit, modifier: Modifier = Modifier) {
    val c = Linkrot.colors
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(done) {
        if (done) {
            delay(1500)
            done = false
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .border(1.dp, c.line, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(c.codeBg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            fontFamily = Mono,
            fontSize = 13.6.sp,
            maxLines = 1,
            softWrap = false,
            color = c.fg,
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 11.dp, vertical = 8.dp),
        )
        Box(Modifier.fillMaxHeight().width(1.dp).background(c.line))
        TextButton(
            onClick = {
                onCopy()
                done = true
            },
            shape = RoundedCornerShape(0.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Text(if (done) "✓" else "Copy", color = if (done) c.accent else c.muted, fontSize = 14.sp)
        }
    }
}

/** The small upper case heading of a section (.terminal h2). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier, fontSize = 12.8.sp, letterSpacing = 1.sp, color = Linkrot.colors.muted)
}

/** The numbered steps of the about page. */
@Composable
fun Steps(steps: List<@Composable () -> Unit>) {
    val c = Linkrot.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEachIndexed { index, step ->
            Row {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(c.codeBg).border(1.dp, c.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${index + 1}", fontSize = 12.8.sp, fontWeight = FontWeight.Bold, color = c.accent)
                }
                Spacer(Modifier.width(11.dp))
                Box(Modifier.weight(1f)) { step() }
            }
        }
    }
}

/** Choice chips in the colours of the pages. */
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Linkrot.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in options) {
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                shape = RoundedCornerShape(8.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = c.card,
                    labelColor = c.fg,
                    selectedContainerColor = c.accent,
                    selectedLabelColor = c.accentFg,
                ),
                border = FilterChipDefaults.filterChipBorder(enabled = true, selected = option == selected, borderColor = c.line, selectedBorderColor = c.accent),
            )
        }
    }
}

/** A QR code as a bitmap: black on white with a quiet zone, as on the download page. */
fun qrBitmap(text: String, pixels: Int = 512): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, pixels, pixels, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
    val bitmap = createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            bitmap[x, y] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    return bitmap
}

/** The QR dialog of the download page: the link of a file to scan, and Close. */
@Composable
fun QrDialog(url: String, onDismiss: () -> Unit) {
    val image = remember(url) { qrBitmap(url).asImageBitmap() }
    Dialog(onDismissRequest = onDismiss) {
        LinkrotCard(padding = PaddingValues(20.dp)) {
            Image(
                image,
                contentDescription = "QR code of the link",
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
            )
            Text(
                "Scan to open this page",
                fontSize = 13.6.sp,
                color = Linkrot.colors.muted,
                modifier = Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally),
            )
            AltButton("Close", onDismiss, Modifier.fillMaxWidth().padding(top = 16.dp))
        }
    }
}

/** "1.2 MiB .pdf" text with the badge, as the .meta line of the page. */
@Composable
fun SizeLine(size: String, extension: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(size, color = Linkrot.colors.muted)
        if (extension != null) {
            Spacer(Modifier.width(6.dp))
            ExtensionBadge(extension)
        }
    }
}

/** Muted text with bold parts, for hints. */
@Composable
fun Hint(text: String, modifier: Modifier = Modifier, strong: String? = null) {
    val c = Linkrot.colors
    Text(
        buildAnnotatedString {
            append(text)
            if (strong != null) withStyle(SpanStyle(fontFamily = Mono, color = c.fg)) { append(strong) }
        },
        modifier = modifier,
        fontSize = 13.6.sp,
        color = c.muted,
    )
}
