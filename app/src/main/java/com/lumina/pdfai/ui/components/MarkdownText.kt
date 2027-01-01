package com.lumina.pdfai.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.pdfai.ai.ScriptSplitter

/**
 * Just enough Markdown for AI answers: headings, bullets and bold. Each line
 * picks its own direction, so Arabic lines sit on the right.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        text.split('\n').forEach { raw ->
            var line = raw.trimEnd()
            if (line.isBlank()) {
                Spacer(Modifier.height(8.dp))
                return@forEach
            }
            val heading = line.trimStart().startsWith("#")
            if (heading) line = line.trimStart().trimStart('#').trim()
            line = line.replaceFirst(Regex("^(\\s*)[-*] "), "$1•  ")
            val arabic = ScriptSplitter.arabicRatio(line) > 0.5f
            val base = when {
                heading -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.bodyMedium
            }
            Text(
                text = bold(line),
                style = base.copy(
                    textDirection = TextDirection.Content,
                    fontSize = if (arabic) 22.sp else base.fontSize,
                    lineHeight = if (arabic) 40.sp else base.lineHeight
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun bold(line: String): AnnotatedString = buildAnnotatedString {
    line.split("**").forEachIndexed { index, part ->
        if (index % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        else append(part)
    }
}
