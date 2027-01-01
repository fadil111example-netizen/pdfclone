package com.lumina.pdfai

import com.lumina.pdfai.ai.DocumentContext
import com.lumina.pdfai.ai.LanguageDetector
import com.lumina.pdfai.ai.ScriptBuilder
import com.lumina.pdfai.ai.ScriptSplitter
import com.lumina.pdfai.ai.cloud.AiClient
import com.lumina.pdfai.pdf.PageRanges
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    @Test
    fun `mixed text is split by script`() {
        val runs = ScriptSplitter.split("Nabi bersabda (إنما الأعمال بالنيات) yang artinya amal itu tergantung niat.")
        assertEquals(listOf(false, true, false), runs.map { it.arabic })
        assertTrue(runs[1].text.contains("الأعمال"))
    }

    @Test
    fun `vocalised arabic is detected as arabic`() {
        assertEquals("ar", LanguageDetector.detect("بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ").language)
    }

    @Test
    fun `presentation forms become normal letters`() {
        assertEquals("لا", ScriptSplitter.normalizeArabic("\uFEFB"))
    }

    @Test
    fun `script assigns a voice language per chunk`() {
        val script = ScriptBuilder().build(
            listOf(
                "Ini adalah contoh bacaan yang berisi doa untuk kita semua.\n\n" +
                    "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ\n\nArtinya dengan nama Allah yang Maha Pengasih."
            )
        )
        assertEquals(listOf("id", "ar", "id"), script.chunks.map { it.language })
        assertEquals(script.chunks.indices.toList(), script.chunks.map { it.index })
        assertEquals(script.totalChars, script.chunks.sumOf { it.charCount })
    }

    @Test
    fun `arabic question marks end sentences`() {
        val sentences = ScriptBuilder().splitSentences("هل أنت بخير؟ نعم أنا بخير.")
        assertEquals(2, sentences.size)
    }

    @Test
    fun `numbers end sentences but initials do not`() {
        val builder = ScriptBuilder()
        assertEquals(2, builder.splitSentences("Ini baris 1. Ini baris 2.").size)
        assertEquals(1, builder.splitSentences("Jalan A. Yani sangat panjang.").size)
    }

    @Test
    fun `page ranges keep the written order`() {
        assertEquals(listOf(0, 1, 2, 4, 8, 7), PageRanges.parse("1-3, 5, 9-8", 10))
        assertThrows(IllegalArgumentException::class.java) { PageRanges.parse("0", 10) }
        assertThrows(IllegalArgumentException::class.java) { PageRanges.parse("11", 10) }
        assertThrows(IllegalArgumentException::class.java) { PageRanges.parse("a-b", 10) }
        assertThrows(IllegalArgumentException::class.java) { PageRanges.parse(" ", 10) }
    }

    @Test
    fun `long documents send the matching pages within budget`() {
        val pages = List(100) { "isi halaman biasa ".repeat(100) + if (it == 70) " fotosintesis" else "" }
        val result = DocumentContext.build(pages, "apa itu fotosintesis", 0, false, budget = 10_000)
        assertTrue(result.text.contains("[Halaman 71]"))
        assertTrue(result.text.length <= 11_000)
        val overview = DocumentContext.build(pages, "ringkas", 0, true, budget = 20_000)
        assertTrue(overview.text.contains("[Halaman 100]"))
        assertTrue(overview.text.length <= 21_000)
    }

    @Test
    fun `wav header describes the pcm data`() {
        val wav = AiClient.wav(byteArrayOf(1, 2, 3, 4), 24_000)
        assertEquals(48, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), wav.copyOfRange(44, 48))
    }
}
