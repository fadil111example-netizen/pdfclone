package com.lumina.pdfai.ai

/**
 * Chooses which part of a document to send to the AI.
 *
 * Short documents go whole. Long ones cannot, so either every page is sampled
 * (summaries) or the pages that best match the question are picked.
 */
object DocumentContext {

    const val BUDGET = 60_000

    data class Result(val text: String, val complete: Boolean)

    fun build(
        pages: List<String>,
        question: String,
        currentPage: Int,
        overview: Boolean,
        budget: Int = BUDGET
    ): Result {
        if (pages.isEmpty()) return Result("", true)
        val total = pages.sumOf { it.length }
        if (total <= budget) return Result(render(pages.indices.toList(), pages, Int.MAX_VALUE), true)

        if (overview) {
            // An even slice of every page (or of evenly spaced pages).
            val step = (pages.size / 150).coerceAtLeast(1)
            val chosen = pages.indices.step(step).toList()
            return Result(render(chosen, pages, (budget / chosen.size - 20).coerceAtLeast(100)), false)
        }

        val words = Regex("[\\p{L}\\p{N}]{3,}").findAll(question.lowercase())
            .map { it.value }.toSet()
        val scored = pages.indices.map { index ->
            val text = pages[index].lowercase()
            index to words.count { text.contains(it) }
        }.sortedByDescending { it.second }

        val order = LinkedHashSet<Int>()
        listOf(currentPage, currentPage - 1, currentPage + 1).forEach { if (it in pages.indices) order += it }
        scored.filter { it.second > 0 }.forEach { order += it.first }
        pages.indices.forEach { order += it }

        val picked = mutableListOf<Int>()
        var used = 0
        for (index in order) {
            val cost = pages[index].length.coerceAtMost(8_000) + 20
            if (used + cost > budget) break
            picked += index
            used += cost
        }
        return Result(render(picked.sorted(), pages, 8_000), false)
    }

    private fun render(indices: List<Int>, pages: List<String>, perPage: Int): String =
        indices.joinToString("\n\n") { "[Halaman ${it + 1}]\n${pages[it].trim().take(perPage)}" }
}
