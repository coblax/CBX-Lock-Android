package com.coblax.examlock.ui.exam

/**
 * The built-in keyboard's pages. It is the fallback when the student's own keyboard is
 * rejected, so it has to type what an exam answer needs: letters, digits, the usual
 * punctuation (comma and question mark included), and the signs of a calculation.
 * Plain data, so the layout can be checked without a screen.
 */
internal enum class ExamKeyboardLayer {
    Letters,
    Symbols,
    MoreSymbols
}

internal object ExamKeyboardLayouts {
    val LetterRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    /** Shown small on the first letter row; a long press types it. */
    const val TopRowDigits = "1234567890"

    val SymbolRows = listOf(
        "1234567890",
        "@#\$%&-+()",
        "*\"':;!?"
    )

    val MoreSymbolRows = listOf(
        "~`|{}[]<>^",
        "\\/_=×÷°±²",
        "√π≈≠≤≥…"
    )

    const val Comma = ","
    const val Period = "."
    const val Space = " "

    /** The three rows of keys between the top of the panel and the bottom row. */
    fun rows(layer: ExamKeyboardLayer): List<String> = when (layer) {
        ExamKeyboardLayer.Letters -> LetterRows
        ExamKeyboardLayer.Symbols -> SymbolRows
        ExamKeyboardLayer.MoreSymbols -> MoreSymbolRows
    }

    /** Every character a student can type from the layer, in reading order. */
    fun characters(layer: ExamKeyboardLayer): List<String> =
        rows(layer).flatMap { row -> row.map { it.toString() } } + listOf(Comma, Period, Space)

    /** The digit under a first-row letter, or null for any other key. */
    fun hintFor(letter: Char): Char? {
        val index = LetterRows.first().indexOf(letter)
        return if (index >= 0) TopRowDigits[index] else null
    }
}
