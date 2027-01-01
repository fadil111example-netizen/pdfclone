package com.lumina.pdfai.ai

import java.text.Normalizer

/** A run of text written in one script, so one voice can pronounce all of it. */
data class ScriptRun(val text: String, val arabic: Boolean)

/** Arabic-script helpers: PDFs mix Latin prose with Quran quotes, terms and doa. */
object ScriptSplitter {

    fun isArabicChar(c: Char): Boolean =
        c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\u08A0'..'\u08FF' ||
            c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFC'

    fun containsArabic(text: String): Boolean = text.any { isArabicChar(it) && it.isLetter() }

    /** Share of letters that are Arabic, 0..1. */
    fun arabicRatio(text: String): Float {
        var arabic = 0
        var letters = 0
        for (c in text) {
            if (!c.isLetter()) continue
            letters++
            if (isArabicChar(c)) arabic++
        }
        return if (letters == 0) 0f else arabic.toFloat() / letters
    }

    /**
     * Many PDFs store Arabic as presentation forms (the shaped glyphs), which
     * speech engines spell out or skip. NFKC folds them back to real letters.
     */
    fun normalizeArabic(text: String): String {
        if (text.none { it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFC' }) return text
        val out = StringBuilder(text.length)
        for (c in text) {
            if (c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFC') {
                out.append(Normalizer.normalize(c.toString(), Normalizer.Form.NFKC))
            } else {
                out.append(c)
            }
        }
        return out.toString()
    }

    /**
     * Splits [text] where the alphabet changes. Digits, spaces and punctuation
     * stay with the run before them.
     */
    fun split(text: String): List<ScriptRun> {
        val runs = mutableListOf<ScriptRun>()
        val current = StringBuilder()
        var arabic: Boolean? = null

        fun flush() {
            val value = current.toString().trim()
            if (value.any { it.isLetterOrDigit() }) runs += ScriptRun(value, arabic == true)
            current.clear()
        }

        for (c in text) {
            if (c.isLetter()) {
                val next = isArabicChar(c)
                if (arabic != null && next != arabic) {
                    // An opening bracket or quote belongs to what follows it.
                    var cut = current.length
                    while (cut > 0 && current[cut - 1] in "([{\"'«﴿") cut--
                    val carry = current.substring(cut)
                    current.setLength(cut)
                    flush()
                    current.append(carry)
                }
                arabic = next
            }
            current.append(c)
        }
        flush()
        return runs
    }
}
