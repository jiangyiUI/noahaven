package dev.anilbeesetti.nextplayer.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderTest {

    @Test
    fun numericChunksAreComparedByValue() {
        val input = listOf("10", "2", "1", "20").map { it.lowercase() }
        assertEquals(listOf("1", "2", "10", "20"), input.sortedWith(naturalStringComparator))
    }

    @Test
    fun zeroPaddedAndPlainNumbersSortNumerically() {
        val input = listOf("001.jpg", "2.jpg", "0001.jpg", "10.jpg", "1.jpg").map { it.lowercase() }
        assertEquals(
            listOf("0001.jpg", "001.jpg", "1.jpg", "2.jpg", "10.jpg"),
            input.sortedWith(naturalStringComparator),
        )
    }

    @Test
    fun mixedTextAndNumbers() {
        val input = listOf(
            "chapter 10",
            "chapter 2",
            "chapter 1",
            "chapter 20",
        ).map { it.lowercase() }
        assertEquals(
            listOf("chapter 1", "chapter 2", "chapter 10", "chapter 20"),
            input.sortedWith(naturalStringComparator),
        )
    }

    @Test
    fun textFallbackIsLexicographic() {
        val input = listOf("banana", "apple", "cherry").map { it.lowercase() }
        assertEquals(
            listOf("apple", "banana", "cherry"),
            input.sortedWith(naturalStringComparator),
        )
    }

    @Test
    fun prefixShorterStringComesFirst() {
        val input = listOf("abc", "abcd", "ab").map { it.lowercase() }
        assertEquals(listOf("ab", "abc", "abcd"), input.sortedWith(naturalStringComparator))
    }

    @Test
    fun multiNumberSegmentsStayStable() {
        val input = listOf("vol-2-ch-10", "vol-2-ch-2", "vol-1-ch-9").map { it.lowercase() }
        assertEquals(
            listOf("vol-1-ch-9", "vol-2-ch-2", "vol-2-ch-10"),
            input.sortedWith(naturalStringComparator),
        )
    }
}
