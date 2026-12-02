package com.coblax.examlock.ui.exam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamKeyboardLayoutsTest {
    private fun typable(): Set<String> =
        ExamKeyboardLayer.entries.flatMap { ExamKeyboardLayouts.characters(it) }.toSet()

    @Test
    fun everyLetterAndDigitCanBeTyped() {
        val letters = ('a'..'z').map { it.toString() }
        val digits = ('0'..'9').map { it.toString() }
        val missing = (letters + digits).filterNot { it in typable() }
        assertTrue("cannot type: $missing", missing.isEmpty())
    }

    /** An essay or a short answer needs these; the old keyboard had only @ . - / and no comma. */
    @Test
    fun theUsualAnswerPunctuationCanBeTyped() {
        val needed = listOf(",", ".", "?", "!", ":", ";", "'", "\"", "(", ")", "-", "+", "=", "/", "%", "@", "*", "_")
        val missing = needed.filterNot { it in typable() }
        assertTrue("cannot type: $missing", missing.isEmpty())
    }

    @Test
    fun theSignsOfACalculationCanBeTyped() {
        val needed = listOf("+", "-", "×", "÷", "=", "(", ")", "%", "^", "√", "π", "²", "°")
        val missing = needed.filterNot { it in typable() }
        assertTrue("cannot type: $missing", missing.isEmpty())
    }

    @Test
    fun commaPeriodAndSpaceAreOnEveryPage() {
        ExamKeyboardLayer.entries.forEach { layer ->
            val typed = ExamKeyboardLayouts.characters(layer)
            assertTrue("$layer", typed.containsAll(listOf(",", ".", " ")))
        }
    }

    @Test
    fun rowsFitTheKeyWidths() {
        // Letters 10 / 9 / 7 keys between the shift and delete keys; symbol pages 10 / 9-10 / 7.
        assertEquals(listOf(10, 9, 7), ExamKeyboardLayouts.rows(ExamKeyboardLayer.Letters).map { it.length })
        assertEquals(listOf(10, 9, 7), ExamKeyboardLayouts.rows(ExamKeyboardLayer.Symbols).map { it.length })
        assertEquals(listOf(10, 9, 7), ExamKeyboardLayouts.rows(ExamKeyboardLayer.MoreSymbols).map { it.length })
    }

    @Test
    fun theFirstLetterRowCarriesTheDigitsInOrder() {
        assertEquals('1', ExamKeyboardLayouts.hintFor('q'))
        assertEquals('5', ExamKeyboardLayouts.hintFor('t'))
        assertEquals('0', ExamKeyboardLayouts.hintFor('p'))
        assertNull(ExamKeyboardLayouts.hintFor('a'))
        assertEquals(10, ExamKeyboardLayouts.TopRowDigits.length)
    }

    @Test
    fun noKeyIsDuplicatedWithinAPage() {
        ExamKeyboardLayer.entries.forEach { layer ->
            val keys = ExamKeyboardLayouts.rows(layer).flatMap { row -> row.map { it } }
            assertEquals("$layer", keys.size, keys.toSet().size)
        }
    }
}
