package com.drdisagree.teledrive.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {

    private fun sorted(vararg names: String): List<String> =
        names.toList().sortedBy { NaturalOrder.key(it) }

    @Test
    fun `numbers sort by value, not by text`() {
        assertEquals(listOf("img 2", "img 9", "img 10"), sorted("img 10", "img 9", "img 2"))
    }

    @Test
    fun `leading zeros do not change the value`() {
        assertEquals(listOf("a1", "a02", "a10"), sorted("a10", "a02", "a1"))
    }

    @Test
    fun `case is ignored`() {
        assertEquals(
            listOf("Apple", "banana"),
            sorted("banana", "Apple")
        )
    }

    @Test
    fun `long numbers still sort numerically`() {
        assertEquals(
            listOf("IMG_999999999.jpg", "IMG_1000000000.jpg", "IMG_10000000000.jpg"),
            sorted("IMG_10000000000.jpg", "IMG_1000000000.jpg", "IMG_999999999.jpg")
        )
    }

    @Test
    fun `digit runs sort before letters`() {
        assertTrue(NaturalOrder.key("a2") < NaturalOrder.key("ab"))
    }

    @Test
    fun `the same name always produces the same key`() {
        assertEquals(NaturalOrder.key("Photo 2024-01-02 (1).jpg"), NaturalOrder.key("Photo 2024-01-02 (1).jpg"))
    }
}
