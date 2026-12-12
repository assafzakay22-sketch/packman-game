package com.example.screenshotorganizer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicateHashTest {
    @Test fun hashesContentAndKeepsFirstCopy() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DuplicateHash.sha256("abc".toByteArray()))
        assertEquals(listOf("second"), DuplicateHash.duplicates(listOf(
            "first" to "same", "second" to "same", "third" to "different", "unknown" to ""
        )))
    }
}
