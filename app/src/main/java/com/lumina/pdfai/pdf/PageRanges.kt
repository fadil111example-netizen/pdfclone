package com.lumina.pdfai.pdf

/** Parses "1-3, 5, 9-7" into zero-based page indexes, keeping the written order. */
object PageRanges {

    fun parse(input: String, pageCount: Int): List<Int> {
        val result = mutableListOf<Int>()
        val parts = input.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        require(parts.isNotEmpty()) { "Tulis halaman yang diambil, misalnya 1-3, 5" }
        for (part in parts) {
            val bounds = part.split('-').map { it.trim().toIntOrNull() }
            require(bounds.size in 1..2 && bounds.none { it == null }) { "Format halaman tidak dikenali: $part" }
            val from = bounds.first()!!
            val to = bounds.last()!!
            require(from in 1..pageCount && to in 1..pageCount) {
                "Halaman di luar jangkauan (1–$pageCount): $part"
            }
            val range = if (from <= to) from..to else from downTo to
            range.forEach { result += it - 1 }
        }
        return result
    }
}
