package com.nemotron.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val MD_TEXT = Color(0xFFF1F5F9)
private val MD_MUTED = Color(0xFF94A3B8)
private val MD_ACCENT = Color(0xFF93C5FD)
private val MD_CODE_BG = Color(0xFF0B1220)
private val MD_INLINE_BG = Color(0xFF1E293B)
private val MD_CODE_TEXT = Color(0xFFA5F3FC)
private val MD_BORDER = Color(0xFF27344B)

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class ListItem(
        val indent: Int,
        val bullet: String,
        val text: String,
        val checked: Boolean? = null
    ) : MdBlock()
    data class Code(val lang: String, val code: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    object Rule : MdBlock()
    data class Table(val rows: List<List<String>>) : MdBlock()
}

private val HEADING_RE = Regex("^\\s*(#{1,6})\\s+(.*)$")
private val HR_RE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
private val BULLET_RE = Regex("^(\\s*)[-*+]\\s+(?:\\[([ xX])\\]\\s+)?(.*)$")
private val NUMBER_RE = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
private val QUOTE_RE = Regex("^\\s*>\\s?(.*)$")
private val TABLE_SEP_RE = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

private fun parseMarkdown(raw: String): List<MdBlock> {
    val text = raw.replace("\r\n", "\n").replace('\r', '\n')
    val lines = text.split("\n")
    val out = mutableListOf<MdBlock>()
    val para = mutableListOf<String>()
    var i = 0

    fun flushPara() {
        if (para.isEmpty()) return
        val body = para.joinToString("\n").trim()
        para.clear()
        if (body.isNotEmpty()) out.add(MdBlock.Paragraph(body))
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        // Fenced code block (unclosed fence is tolerated while streaming).
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            flushPara()
            val fence = if (trimmed.startsWith("```")) "```" else "~~~"
            val lang = trimmed.removePrefix(fence).trim()
            val code = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                code.add(lines[i])
                i++
            }
            if (i < lines.size) i++
            out.add(MdBlock.Code(lang, code.joinToString("\n")))
            continue
        }

        if (trimmed.isEmpty()) {
            flushPara()
            i++
            continue
        }

        if (HR_RE.matchEntire(line) != null) {
            flushPara()
            out.add(MdBlock.Rule)
            i++
            continue
        }

        val headingMatch = HEADING_RE.matchEntire(line)
        if (headingMatch != null) {
            flushPara()
            out.add(MdBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim().trimEnd('#').trim()))
            i++
            continue
        }

        // Simple pipe table: header row followed by a separator row.
        if (i + 1 < lines.size && trimmed.contains('|') && TABLE_SEP_RE.matchEntire(lines[i + 1]) != null) {
            flushPara()
            val rows = mutableListOf<List<String>>()
            rows.add(splitTableRow(lines[i]))
            i += 2
            while (i < lines.size && lines[i].trim().isNotEmpty() && lines[i].contains('|')) {
                rows.add(splitTableRow(lines[i]))
                i++
            }
            out.add(MdBlock.Table(rows))
            continue
        }

        val quoteMatch = QUOTE_RE.matchEntire(line)
        if (quoteMatch != null) {
            flushPara()
            val q = mutableListOf(quoteMatch.groupValues[1])
            i++
            while (i < lines.size) {
                val next = QUOTE_RE.matchEntire(lines[i]) ?: break
                q.add(next.groupValues[1])
                i++
            }
            out.add(MdBlock.Quote(q.joinToString("\n")))
            continue
        }

        val bulletMatch = BULLET_RE.matchEntire(line)
        if (bulletMatch != null) {
            flushPara()
            val indent = bulletMatch.groupValues[1].length / 2
            val check = if (bulletMatch.groupValues[2].isEmpty()) null else bulletMatch.groupValues[2].equals("x", true)
            out.add(MdBlock.ListItem(indent, "•", bulletMatch.groupValues[3], check))
            i++
            continue
        }

        val numberMatch = NUMBER_RE.matchEntire(line)
        if (numberMatch != null) {
            flushPara()
            val indent = numberMatch.groupValues[1].length / 2
            out.add(MdBlock.ListItem(indent, numberMatch.groupValues[2] + ".", numberMatch.groupValues[3]))
            i++
            continue
        }

        para.add(line)
        i++
    }
    flushPara()
    return out
}

private fun closeIndexOf(src: String, from: Int, marker: String): Int {
    val end = src.indexOf(marker, from)
    return if (end > from) end else -1
}

private fun inlineMd(text: String, base: SpanStyle): AnnotatedString = buildAnnotatedString {
    appendInline(this, text, base)
}

private fun appendInline(builder: AnnotatedString.Builder, src: String, style: SpanStyle) {
    var i = 0
    while (i < src.length) {
        if (src.startsWith("***", i)) {
            val end = closeIndexOf(src, i + 3, "***")
            if (end > 0) {
                val s = style.copy(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                builder.withStyle(s) { appendInline(this, src.substring(i + 3, end), s) }
                i = end + 3
                continue
            }
        }
        if (src.startsWith("**", i) || src.startsWith("__", i)) {
            val mark = src.substring(i, i + 2)
            val end = closeIndexOf(src, i + 2, mark)
            if (end > 0) {
                val s = style.copy(fontWeight = FontWeight.Bold)
                builder.withStyle(s) { appendInline(this, src.substring(i + 2, end), s) }
                i = end + 2
                continue
            }
        }
        if (src.startsWith("~~", i)) {
            val end = closeIndexOf(src, i + 2, "~~")
            if (end > 0) {
                val s = style.copy(textDecoration = TextDecoration.LineThrough)
                builder.withStyle(s) { appendInline(this, src.substring(i + 2, end), s) }
                i = end + 2
                continue
            }
        }
        if (src[i] == '`') {
            val end = closeIndexOf(src, i + 1, "`")
            if (end > 0) {
                val s = style.copy(
                    fontFamily = FontFamily.Monospace,
                    background = MD_INLINE_BG,
                    color = MD_CODE_TEXT
                )
                builder.withStyle(s) { append(src.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        }
        if (src[i] == '[') {
            val sep = src.indexOf("](", i + 1)
            val end = if (sep > i + 1) src.indexOf(')', sep + 2) else -1
            if (sep > i + 1 && end > sep + 2) {
                val label = src.substring(i + 1, sep)
                val url = src.substring(sep + 2, end)
                if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
                    val s = style.copy(color = MD_ACCENT, textDecoration = TextDecoration.Underline)
                    builder.withLink(LinkAnnotation.Url(url)) {
                        withStyle(s) { appendInline(this, label, s) }
                    }
                    i = end + 1
                    continue
                }
            }
        }
        if ((src[i] == '*' || src[i] == '_') && !src.startsWith("**", i) && !src.startsWith("__", i)) {
            val mark = src[i].toString()
            val end = closeIndexOf(src, i + 1, mark)
            if (end > 0) {
                val s = style.copy(fontStyle = FontStyle.Italic)
                builder.withStyle(s) { appendInline(this, src.substring(i + 1, end), s) }
                i = end + 1
                continue
            }
        }
        builder.append(src[i])
        i++
    }
}

@Composable
private fun MdInline(text: String, style: TextStyle = TextStyle.Default) {
    val base = SpanStyle(
        color = style.color,
        fontSize = style.fontSize,
        fontWeight = style.fontWeight,
        fontStyle = style.fontStyle,
        fontFamily = style.fontFamily,
        textDecoration = style.textDecoration
    )
    Text(inlineMd(text, base), style = style)
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1600); copied = false } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MD_CODE_BG)
            .border(1.dp, MD_BORDER, RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                block.lang.ifBlank { "code" },
                color = MD_MUTED, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (copied) "Copied" else "Copy",
                color = MD_ACCENT, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        try {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("code", block.code))
                            copied = true
                        } catch (e: Exception) {
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(
            block.code.ifEmpty { " " },
            color = Color(0xFFD8E8F5), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
            lineHeight = 17.sp,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
        )
    }
}

@Composable
private fun MdTable(rows: List<List<String>>) {
    if (rows.isEmpty()) return
    val colCount = rows.maxOf { it.size }.coerceAtMost(6)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(10.dp))
            .background(MD_CODE_BG)
            .border(1.dp, MD_BORDER, RoundedCornerShape(10.dp))
    ) {
        rows.forEachIndexed { r, row ->
            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                for (c in 0 until colCount) {
                    val cell = row.getOrNull(c).orEmpty()
                    MdInline(
                        cell,
                        TextStyle(
                            color = if (r == 0) Color.White else MD_TEXT,
                            fontSize = 12.sp,
                            fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal
                        )
                    )
                    Spacer(Modifier.width(12.dp))
                }
            }
            if (r == 0) Box(Modifier.fillMaxWidth().height(1.dp).background(MD_BORDER))
        }
    }
}

@Composable
fun MarkdownText(raw: String, modifier: Modifier = Modifier) {
    val blocks = remember(raw) { parseMarkdown(raw) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Heading -> {
                    val size = when (block.level) {
                        1 -> 20.sp
                        2 -> 18.sp
                        3 -> 16.sp
                        4 -> 15.sp
                        5 -> 14.sp
                        else -> 13.sp
                    }
                    MdInline(
                        block.text,
                        TextStyle(
                            color = if (block.level <= 2) Color.White else Color(0xFFE2E8F0),
                            fontSize = size, fontWeight = FontWeight.Bold,
                            lineHeight = (size.value * 1.25f).sp
                        )
                    )
                }
                is MdBlock.Paragraph -> MdInline(
                    block.text,
                    TextStyle(color = MD_TEXT, fontSize = 14.sp, lineHeight = 20.sp)
                )
                is MdBlock.ListItem -> Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = (block.indent * 14).dp.coerceAtMost(42.dp)),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        block.checked?.let { if (it) "☑" else "☐" } ?: block.bullet,
                        color = MD_ACCENT, fontSize = 14.sp
                    )
                    MdInline(
                        block.text,
                        TextStyle(
                            color = MD_TEXT, fontSize = 14.sp, lineHeight = 20.sp,
                            textDecoration = if (block.checked == true) TextDecoration.LineThrough else null
                        )
                    )
                }
                is MdBlock.Code -> CodeBlock(block)
                is MdBlock.Quote -> Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp)
                ) {
                    Box(
                        Modifier.width(3.dp).height(18.dp)
                            .clip(RoundedCornerShape(2.dp)).background(MD_ACCENT)
                    )
                    Spacer(Modifier.width(9.dp))
                    MdInline(
                        block.text,
                        TextStyle(color = MD_MUTED, fontSize = 13.sp, fontStyle = FontStyle.Italic, lineHeight = 19.sp)
                    )
                }
                MdBlock.Rule -> Box(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(MD_BORDER)
                )
                is MdBlock.Table -> MdTable(block.rows)
            }
        }
    }
}
