package com.example.screenshotorganizer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ClassifierTest {
    @Test fun recognizesTextAndLabels() {
        assertEquals("Receipts", Classifier.classify("SUBTOTAL $12", emptyList()))
        assertEquals("Maps", Classifier.classify("", listOf("Map", "Directions")))
        assertEquals("Tickets/QR Codes", Classifier.classify("QR CODE", emptyList()))
        assertEquals("Code", Classifier.classify("import kotlin", emptyList()))
        assertEquals("Other", Classifier.classify("nothing relevant", emptyList()))
    }

    @Test fun classificationHasDeterministicPriority() {
        assertEquals("Receipts", Classifier.classify("receipt and message", emptyList()))
    }
}
