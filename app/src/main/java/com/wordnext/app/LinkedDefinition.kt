package com.wordnext.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.wordnext.app.model.Catalog
import com.wordnext.app.model.Word
import kotlin.math.roundToInt

private val tokens = Regex("[A-Za-z]+(?:['’-][A-Za-z]+)*")
private data class WordLink(val start: Int, val end: Int, val word: Word)

@Composable
internal fun LinkedDefinition(definition: String, owner: Word, catalog: Catalog, openWord: (String) -> Unit) {
    val links = remember(definition, owner.id, catalog) {
        tokens.findAll(definition).mapNotNull { match ->
            val word = catalog.findWord(match.value)?.takeUnless { it.id == owner.id }
            word?.let { WordLink(match.range.first, match.range.last + 1, it) }
        }.toList()
    }
    var selected by remember { mutableStateOf<WordLink?>(null) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val underline = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val text = remember(definition, links) {
        buildAnnotatedString {
            var end = 0
            links.forEach { link ->
                append(definition.substring(end, link.start))
                withLink(LinkAnnotation.Clickable(link.word.id, linkInteractionListener = { selected = link })) {
                    append(definition.substring(link.start, link.end))
                }
                end = link.end
            }
            append(definition.substring(end))
        }
    }
    Box {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            onTextLayout = { layout = it }, modifier = Modifier.drawWithContent {
                drawContent()
                layout?.let { textLayout ->
                    links.forEach { link ->
                        (link.start until link.end).groupBy(textLayout::getLineForOffset).forEach { (line, offsets) ->
                            val bounds = offsets.map(textLayout::getBoundingBox)
                            val y = textLayout.getLineBaseline(line) + 2.dp.toPx()
                            drawLine(underline, Offset(bounds.minOf { it.left }, y),
                                Offset(bounds.maxOf { it.right }, y), strokeWidth = 1.dp.toPx())
                        }
                    }
                }
            })
        selected?.let { link ->
            layout?.let { textLayout ->
                val first = textLayout.getBoundingBox(link.start)
                val last = textLayout.getBoundingBox(link.end - 1)
                val anchor = if (textLayout.getLineForOffset(link.start) == textLayout.getLineForOffset(link.end - 1)) {
                    Rect(minOf(first.left, last.left), first.top, maxOf(first.right, last.right), first.bottom)
                } else first
                WordPreview(link.word, anchor, { selected = null }) {
                    selected = null
                    openWord(link.word.id)
                }
            }
        }
    }
}

@Composable
private fun WordPreview(word: Word, anchor: Rect, dismiss: () -> Unit, open: () -> Unit) {
    val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(anchor, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
                val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
                val x = anchorBounds.left + anchor.center.x.roundToInt() - popupContentSize.width / 2
                val above = anchorBounds.top + anchor.top.roundToInt() - popupContentSize.height - margin
                val below = anchorBounds.top + anchor.bottom.roundToInt() + margin
                return IntOffset(x.coerceIn(margin, maxX), (if (above >= margin) above else below).coerceIn(margin, maxY))
            }
        }
    }
    Popup(position, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        Surface(modifier = Modifier.widthIn(max = 290.dp), shape = MaterialTheme.shapes.medium,
            tonalElevation = 5.dp, shadowElevation = 6.dp) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(word.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Column(Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    word.senses.forEach { sense ->
                        Text(sense.part + " " + sense.definition, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = open) { Text("查看词条") }
            }
        }
    }
}
