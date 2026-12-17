package com.pravix.gpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Lightweight Markdown renderer for chat replies: headings, bold/italic,
 * lists, quotes, inline code, fenced code blocks (distinct surface, syntax
 * tint, copy button) and LaTeX ($…$, $$…$$, \(…\), \[…\]) converted to
 * readable Unicode maths. Streaming-safe: an unclosed fence renders as code.
 * Emoji render via the default font fallback (no explicit SansSerif).
 */
@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val scheme = MaterialTheme.colorScheme
    val palette = Palette(
        codeBg = scheme.onSurface.copy(alpha = 0.14f),
        link = scheme.primary,
        keyword = scheme.secondary,
        func = scheme.primary,
        string = Color(0xFF7EE2A0),
        number = Color(0xFFFFB86B),
        comment = scheme.onSurfaceVariant
    )
    val blocks = remember(text) { parseBlocks(text, palette) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Para -> Text(
                    block.text, color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = if (block.centered) TextAlign.Center else TextAlign.Start,
                    modifier = if (block.centered) Modifier.fillMaxWidth() else Modifier
                )
                is Block.Heading -> Text(
                    block.text, color = textColor,
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold, fontSize = 17.sp
                        )
                    },
                    modifier = Modifier.padding(top = 4.dp)
                )
                is Block.Quote -> Row(verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.size(width = 3.dp, height = 20.dp)
                            .background(scheme.primary.copy(alpha = 0.7f), RoundedCornerShape(2.dp))
                    )
                    Text(
                        block.text, color = textColor.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
                is Block.Bullet -> Text(
                    block.text, color = textColor,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 4.dp)
                )
                is Block.Code -> CodeBlock(block.lang, block.code, palette)
                Block.Divider -> HorizontalDivider(
                    color = scheme.outline, modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

private data class Palette(
    val codeBg: Color,
    val link: Color,
    val keyword: Color,
    val func: Color,
    val string: Color,
    val number: Color,
    val comment: Color
)

private sealed interface Block {
    data class Para(val text: AnnotatedString, val centered: Boolean = false) : Block
    data class Heading(val level: Int, val text: AnnotatedString) : Block
    data class Quote(val text: AnnotatedString) : Block
    data class Bullet(val text: AnnotatedString) : Block
    data class Code(val lang: String, val code: String) : Block
    data object Divider : Block
}

private val codeIndicatorRe =
    Regex("""^\s*(def|class|return|import|from|for|while|if|else|elif|fun|val|var|let|const|print|function|package|public|private)\b|->|::|\(\)|\{\s*$|;\s*$|^\s+\S""")

private fun looksLikeCode(code: String): Boolean {
    val codeLines = code.lines().filter { it.isNotBlank() }
    if (codeLines.isEmpty()) return false
    val hits = codeLines.count { codeIndicatorRe.containsMatchIn(it) }
    return hits >= 2 || hits * 3 >= codeLines.size
}

private val headingRe = Regex("""^(#{1,6})\s+(.*)$""")
private val bulletRe = Regex("""^\s*[-*+]\s+(.*)$""")
private val orderedRe = Regex("""^\s*(\d+)[.)]\s+(.*)$""")
private val quoteRe = Regex("""^\s*>\s?(.*)$""")
private val checkboxRe = Regex("""^\[( |x|X)\]\s+(.*)$""")

private fun parseBlocks(text: String, palette: Palette): List<Block> {
    val lines = text.replace("\r\n", "\n").split("\n")
    val out = mutableListOf<Block>()
    val para = mutableListOf<String>()

    fun flushPara() {
        if (para.isNotEmpty()) {
            out += Block.Para(buildInline(para.joinToString("\n"), palette))
            para.clear()
        }
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()

        // Fenced code (also handles a still-streaming unclosed fence).
        if (trimmed.startsWith("```")) {
            flushPara()
            val lang = trimmed.removePrefix("```").trim()
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                code.append(lines[i]).append("\n")
                i++
            }
            if (i < lines.size) i++ // closing fence
            val codeStr = code.toString().trimEnd('\n')
            // The model sometimes wraps plain prose/jokes/emojis in fences.
            // Only render as a code card when it actually looks like code;
            // otherwise show it as normal readable text.
            if (lang.isBlank() && !looksLikeCode(codeStr)) {
                out += Block.Para(buildInline(codeStr, palette))
            } else {
                out += Block.Code(lang, codeStr)
            }
            continue
        }

        // Display maths: $$ … $$ or \[ … \]
        val isDollarBlock = trimmed.startsWith("$$")
        val isBracketBlock = trimmed.startsWith("\\[")
        if (isDollarBlock || isBracketBlock) {
            flushPara()
            val closer = if (isDollarBlock) "$$" else "\\]"
            var content = trimmed.removePrefix(if (isDollarBlock) "$$" else "\\[")
            if (!content.contains(closer)) {
                i++
                while (i < lines.size && !lines[i].contains(closer)) {
                    content += "\n" + lines[i]
                    i++
                }
                if (i < lines.size) content += "\n" + lines[i]
            }
            content = content.removeSuffix(closer).trim()
            out += Block.Para(
                buildInline(latexToUnicode(content), palette, italic = true),
                centered = true
            )
            i++
            continue
        }

        val heading = headingRe.matchEntire(trimmed)
        val bullet = bulletRe.matchEntire(raw)
        val ordered = orderedRe.matchEntire(raw)
        val quote = quoteRe.matchEntire(raw)
        when {
            trimmed.isEmpty() -> flushPara()
            trimmed.matches(Regex("""^([-*_])(\s*\1){2,}$""")) -> {
                flushPara(); out += Block.Divider
            }
            heading != null -> {
                flushPara()
                out += Block.Heading(
                    minOf(3, heading.groupValues[1].length),
                    buildInline(heading.groupValues[2], palette)
                )
            }
            quote != null -> {
                flushPara()
                val qLines = mutableListOf(quote.groupValues[1])
                i++
                while (i < lines.size) {
                    val q = quoteRe.matchEntire(lines[i]) ?: break
                    qLines += q.groupValues[1]
                    i++
                }
                out += Block.Quote(buildInline(qLines.joinToString("\n"), palette))
                continue
            }
            ordered != null -> {
                flushPara()
                val marker = ordered.groupValues[1] + ". "
                out += Block.Bullet(
                    buildInline(marker + ordered.groupValues[2], palette, markerLen = marker.length)
                )
            }
            bullet != null -> {
                flushPara()
                var content = bullet.groupValues[1]
                var marker = "•  "
                val box = checkboxRe.matchEntire(content)
                if (box != null) {
                    marker = if (box.groupValues[1].equals("x", true)) "☑  " else "☐  "
                    content = box.groupValues[2]
                }
                out += Block.Bullet(buildInline(marker + content, palette, markerLen = marker.length))
            }
            else -> para += raw
        }
        i++
    }
    flushPara()
    return out
}

private fun buildInline(
    s: String,
    palette: Palette,
    bold: Boolean = false,
    italic: Boolean = false,
    strike: Boolean = false,
    markerLen: Int = 0
): AnnotatedString = buildAnnotatedString {
    val base = SpanStyle(
        fontWeight = if (bold) FontWeight.Bold else null,
        fontStyle = if (italic) FontStyle.Italic else null,
        textDecoration = if (strike) TextDecoration.LineThrough else null
    )
    var plainStart = 0

    fun flushPlain(until: Int) {
        if (until > plainStart) {
            withStyle(base) { append(s.substring(plainStart, until)) }
        }
    }

    var i = 0
    while (i < s.length) {
        val c = s[i]
        var consumed = 0
        var style: SpanStyle? = null
        var inner: String? = null

        when {
            c == '`' && !s.startsWith("```", i) -> {
                val end = s.indexOf('`', i + 1)
                if (end > i + 1) {
                    inner = s.substring(i + 1, end)
                    style = SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = palette.codeBg,
                        fontWeight = base.fontWeight,
                        fontStyle = base.fontStyle
                    )
                    consumed = end - i + 1
                }
            }
            s.startsWith("**", i) || s.startsWith("__", i) -> {
                val marker = s.substring(i, i + 2)
                val end = s.indexOf(marker, i + 2)
                if (end > i + 2) {
                    flushPlain(i)
                    append(buildInline(s.substring(i + 2, end), palette, bold = true, italic = italic, strike = strike))
                    i = end + 2; plainStart = i
                }
            }
            s.startsWith("~~", i) -> {
                val end = s.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flushPlain(i)
                    append(buildInline(s.substring(i + 2, end), palette, bold = bold, italic = italic, strike = true))
                    i = end + 2; plainStart = i
                }
            }
            c == '$' && !s.startsWith("$$", i) -> {
                val end = s.indexOf('$', i + 1)
                if (end > i + 1) {
                    inner = latexToUnicode(s.substring(i + 1, end))
                    style = SpanStyle(fontStyle = FontStyle.Italic, fontWeight = base.fontWeight)
                    consumed = end - i + 1
                }
            }
            s.startsWith("\\(", i) -> {
                val end = s.indexOf("\\)", i + 2)
                if (end > i + 2) {
                    inner = latexToUnicode(s.substring(i + 2, end))
                    style = SpanStyle(fontStyle = FontStyle.Italic, fontWeight = base.fontWeight)
                    consumed = end - i + 2
                }
            }
            s.startsWith("\\[", i) -> {
                val end = s.indexOf("\\]", i + 2)
                if (end > i + 2) {
                    inner = latexToUnicode(s.substring(i + 2, end))
                    style = SpanStyle(fontStyle = FontStyle.Italic, fontWeight = base.fontWeight)
                    consumed = end - i + 2
                }
            }
            c == '[' -> {
                val close = s.indexOf("](", i + 1)
                val endParen = if (close > i) s.indexOf(')', close + 2) else -1
                if (close > i + 1 && endParen > close + 2 && !s.substring(close + 2, endParen).contains(' ')) {
                    flushPlain(i)
                    withStyle(
                        SpanStyle(
                            color = palette.link,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = base.fontWeight,
                            fontStyle = base.fontStyle
                        )
                    ) {
                        append(buildInline(s.substring(i + 1, close), palette, bold = bold, italic = italic, strike = strike))
                    }
                    i = endParen + 1; plainStart = i
                }
            }
            c == '*' && !s.startsWith("**", i) -> {
                val end = s.indexOf('*', i + 1)
                if (end > i + 1 && s[end - 1] != ' ') {
                    flushPlain(i)
                    append(buildInline(s.substring(i + 1, end), palette, bold = bold, italic = true, strike = strike))
                    i = end + 1; plainStart = i
                }
            }
            c == '_' && (i == 0 || !s[i - 1].isLetterOrDigit()) -> {
                val end = s.indexOf('_', i + 1)
                if (end > i + 1 && (end == s.lastIndex || !s[end + 1].isLetterOrDigit())) {
                    flushPlain(i)
                    append(buildInline(s.substring(i + 1, end), palette, bold = bold, italic = true, strike = strike))
                    i = end + 1; plainStart = i
                }
            }
        }

        if (inner != null && style != null && consumed > 0) {
            flushPlain(i)
            withStyle(style) { append(inner) }
            i += consumed
            plainStart = i
        } else {
            i++
        }
    }
    flushPlain(s.length)

    if (markerLen > 0 && markerLen <= length) {
        addStyle(
            SpanStyle(fontWeight = FontWeight.Bold, color = palette.link),
            0, markerLen
        )
    }
}

@Composable
private fun CodeBlock(lang: String, code: String, palette: Palette) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) { delay(1500); copied = false }
    }
    val highlighted = remember(code, palette) { highlightCode(code, palette) }
    Surface(
        color = Color(0xFF0B0612).copy(alpha = 0.85f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, scheme.outline, RoundedCornerShape(16.dp))
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp)
            ) {
                Text(
                    text = lang.ifBlank { "code" }.lowercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(code))
                    copied = true
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy code", Modifier.size(14.dp))
                    Text(if (copied) "Copied" else "Copy", style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(color = scheme.outline.copy(alpha = 0.18f))
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(
                        highlighted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

private val codeKeywords = setOf(
    "fun", "val", "var", "return", "if", "else", "elif", "for", "while", "do", "in", "is",
    "import", "from", "class", "def", "print", "true", "false", "null", "None", "True", "False",
    "and", "or", "not", "new", "public", "private", "protected", "static", "void", "int",
    "string", "float", "double", "bool", "let", "const", "fn", "break", "continue", "try",
    "catch", "throw", "throws", "extends", "interface", "object", "package", "async", "await"
)

private fun highlightCode(code: String, palette: Palette): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < code.length) {
        val c = code[i]
        val isLineStart = i == 0 || code[i - 1] == '\n'
        when {
            code.startsWith("//", i) || ((c == '#') && (isLineStart || code[i - 1] == ' ')) -> {
                val end = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                withStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)) {
                    append(code.substring(i, end))
                }
                i = end
            }
            c == '"' || c == '\'' || c == '`' -> {
                var j = i + 1
                while (j < code.length && code[j] != c) {
                    if (code[j] == '\\' && j + 1 < code.length) j++
                    j++
                }
                val end = minOf(code.length, j + 1)
                withStyle(SpanStyle(color = palette.string)) { append(code.substring(i, end)) }
                i = end
            }
            c.isDigit() -> {
                var j = i
                while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                withStyle(SpanStyle(color = palette.number)) { append(code.substring(i, j)) }
                i = j
            }
            c.isLetter() || c == '_' -> {
                var j = i
                while (j < code.length && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                val word = code.substring(i, j)
                val isCall = j < code.length && code[j] == '('
                val style = when {
                    word in codeKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                    isCall -> SpanStyle(color = palette.func)
                    else -> null
                }
                if (style != null) withStyle(style) { append(word) } else append(word)
                i = j
            }
            else -> {
                append(c)
                i++
            }
        }
    }
}

// ---------------------------------------------------------------------------
// LaTeX -> readable Unicode (no raw \frac{1}{\sqrt{5}} left on screen)
// ---------------------------------------------------------------------------

private val latexSymbols = listOf(
    "\\Rightarrow" to "⇒", "\\rightarrow" to "→", "\\leftarrow" to "←",
    "\\infty" to "∞", "\\times" to "×", "\\cdot" to "·", "\\div" to "÷",
    "\\pm" to "±", "\\leq" to "≤", "\\geq" to "≥", "\\neq" to "≠",
    "\\approx" to "≈", "\\forall" to "∀", "\\exists" to "∃",
    "\\emptyset" to "∅", "\\notin" to "∉", "\\subset" to "⊂",
    "\\cup" to "∪", "\\cap" to "∩", "\\Delta" to "Δ", "\\Sigma" to "Σ",
    "\\alpha" to "α", "\\beta" to "β", "\\gamma" to "γ", "\\theta" to "θ",
    "\\lambda" to "λ", "\\sigma" to "σ", "\\phi" to "φ", "\\varphi" to "φ",
    "\\pi" to "π", "\\mu" to "μ", "\\sum" to "Σ", "\\prod" to "Π", "\\int" to "∫"
).sortedByDescending { it.first.length }

private val subscriptMap = mapOf(
    '0' to "₀", '1' to "₁", '2' to "₂", '3' to "₃", '4' to "₄",
    '5' to "₅", '6' to "₆", '7' to "₇", '8' to "₈", '9' to "₉",
    'a' to "ₐ", 'e' to "ₑ", 'h' to "ₕ", 'i' to "ᵢ", 'j' to "ⱼ",
    'k' to "ₖ", 'l' to "ₗ", 'm' to "ₘ", 'n' to "ₙ", 'o' to "ₒ",
    'p' to "ₚ", 'r' to "ᵣ", 's' to "ₛ", 't' to "ₜ", 'u' to "ᵤ",
    'v' to "ᵥ", 'x' to "ₓ"
)

private val superscriptMap = mapOf(
    '0' to "⁰", '1' to "¹", '2' to "²", '3' to "³", '4' to "⁴",
    '5' to "⁵", '6' to "⁶", '7' to "⁷", '8' to "⁸", '9' to "⁹",
    '+' to "⁺", '-' to "⁻", '=' to "⁼", '(' to "⁽", ')' to "⁾",
    'n' to "ⁿ", 'i' to "ⁱ"
)

/** Parses a `{...}` group starting at or after [start]; returns content to end index (exclusive, past `}`). */
private fun parseGroup(s: String, start: Int): Pair<String, Int>? {
    var i = start
    while (i < s.length && s[i] == ' ') i++
    if (i >= s.length || s[i] != '{') return null
    var depth = 0
    val from = i + 1
    while (i < s.length) {
        when (s[i]) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return s.substring(from, i) to (i + 1)
            }
        }
        i++
    }
    return null
}

private fun scriptText(content: String, map: Map<Char, String>, marker: Char): String {
    val mapped = StringBuilder()
    for (ch in content) {
        val u = map[ch]
        if (u == null) return marker + content // unmappable: keep readable fallback
        mapped.append(u)
    }
    return mapped.toString()
}

internal fun latexToUnicode(input: String): String {
    var s = input

    // \frac{A}{B} loops (nested fractions included)
    repeat(12) {
        val idx = s.indexOf("\\frac")
        if (idx < 0) return@repeat
        val a = parseGroup(s, idx + 5) ?: return@repeat
        val b = parseGroup(s, a.second) ?: return@repeat
        s = s.substring(0, idx) + "(" + latexToUnicode(a.first) + ")/(" +
            latexToUnicode(b.first) + ")" + s.substring(b.second)
    }

    // \sqrt{A}
    repeat(8) {
        val idx = s.indexOf("\\sqrt")
        if (idx < 0) return@repeat
        val a = parseGroup(s, idx + 5)
        if (a != null) {
            val inner = latexToUnicode(a.first)
            val wrapped = if (inner.length > 1 || inner.any { it in " +-*/(" }) "√($inner)" else "√$inner"
            s = s.substring(0, idx) + wrapped + s.substring(a.second)
        } else {
            s = s.replaceRange(idx, idx + 5, "√")
        }
    }

    // \text{A} / \operatorname{A}
    for (cmd in listOf("\\text", "\\operatorname")) {
        var idx = s.indexOf(cmd)
        while (idx >= 0) {
            val g = parseGroup(s, idx + cmd.length)
            if (g == null) break
            s = s.substring(0, idx) + g.first + s.substring(g.second)
            idx = s.indexOf(cmd, idx + g.first.length)
        }
    }

    // _{…} ^ {…} and _x ^x scripts
    run {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if ((ch == '_' || ch == '^') && i + 1 < s.length) {
                val map = if (ch == '_') subscriptMap else superscriptMap
                val group = parseGroup(s, i + 1)
                if (group != null) {
                    out.append(scriptText(latexToUnicode(group.first), map, ch))
                    i = group.second
                    continue
                }
                val single = map[s[i + 1]]
                if (single != null) {
                    out.append(single)
                    i += 2
                    continue
                }
            }
            out.append(ch)
            i++
        }
        s = out.toString()
    }

    for ((cmd, uni) in latexSymbols) {
        s = s.replace(Regex(java.util.regex.Pattern.quote(cmd) + "(?![A-Za-z])"), uni)
    }
    s = s.replace("\\left", "").replace("\\right", "")
        .replace("\\displaystyle", "").replace("\\limits", "").replace("\\nolimits", "")
        .replace("\\,", " ").replace("\\;", " ").replace("\\:", " ")
        .replace("\\quad", " ").replace("\\qquad", "  ")
        .replace("\\{", "{").replace("\\}", "}")
        .replace("\\%", "%").replace("\\&", "&")
    s = Regex("""\\([A-Za-z]+)""").replace(s) { it.groupValues[1] }
    s = s.replace("{", "").replace("}", "")
    return s.trim()
}
