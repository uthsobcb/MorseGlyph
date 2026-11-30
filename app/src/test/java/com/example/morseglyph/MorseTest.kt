package com.example.morseglyph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MorseTest {

    @Test
    fun sosDisplay() {
        assertEquals("... --- ...", Morse.encode("SOS").display)
    }

    @Test
    fun lowercaseAndWords() {
        assertEquals(".... .. / - .... . .-. .", Morse.encode("hi there").display)
    }

    @Test
    fun extraSpacesAreIgnored() {
        assertEquals(".... .. / - .... . .-. .", Morse.encode("  hi    there  ").display)
    }

    @Test
    fun timingForSos() {
        // S = 3 dots, O = 3 dashes, S = 3 dots
        // on: 3*1 + 3*3 + 3*1 = 15, inner gaps: 2+2+2 = 6 (1 each), letter gaps: 2*3 = 6
        val encoded = Morse.encode("SOS")
        assertEquals(15 + 6 + 6, encoded.totalUnits)
        assertEquals(9, encoded.steps.count { it.on })
    }

    @Test
    fun wordGapIsSevenUnits() {
        val steps = Morse.encode("E E").steps // dot, 7 off, dot
        assertEquals(3, steps.size)
        assertEquals(7, steps[1].units)
        assertTrue(!steps[1].on)
    }

    @Test
    fun noTrailingOrLeadingGap() {
        val steps = Morse.encode("A B").steps
        assertTrue(steps.first().on)
        assertTrue(steps.last().on)
    }

    @Test
    fun displayIndexPointsAtTheSymbol() {
        val encoded = Morse.encode("A N")
        for (step in encoded.steps.filter { it.on }) {
            val symbol = encoded.display[step.displayIndex]
            assertEquals(if (symbol == '-') 3 else 1, step.units)
        }
    }

    @Test
    fun unsupportedCharactersAreReported() {
        val encoded = Morse.encode("hi অ é")
        assertEquals(".... ..", encoded.display)
        assertEquals("অÉ", encoded.skipped)
    }

    @Test
    fun emptyInput() {
        val encoded = Morse.encode("   ")
        assertEquals("", encoded.display)
        assertTrue(encoded.steps.isEmpty())
    }

    @Test
    fun speedFormula() {
        assertEquals(240L, Morse.unitMs(5))
        assertEquals(60L, Morse.unitMs(20))
    }

    @Test
    fun stepsKnowTheirLetter() {
        val letters = Morse.encode("hi").steps.filter { it.on }.map { it.letter }.joinToString("")
        assertEquals("HHHHII", letters)
    }

    @Test
    fun decodeRoundTrip() {
        assertEquals('S', Morse.decode("..."))
        assertEquals(null, Morse.decode("......."))
    }
}
