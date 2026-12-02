package com.example.esphomecontroller.api

import org.junit.Assert.*
import org.junit.Test

class ProbeReasonTest {
    @Test fun everyFailureHasAShortReasonAndASentence() {
        ProbeFailure.entries.forEach { kind ->
            val short = probeShortReason(kind)
            val sentence = probeReason(kind)
            assertTrue("$kind short reason is a few words", short.isNotBlank() && short.split(' ').size <= 3)
            assertTrue("$kind sentence starts with a capital and has no full stop", sentence.first().isUpperCase() && !sentence.endsWith("."))
            // Results never show addresses or device details.
            listOf(short, sentence).forEach { assertFalse(it, Regex("""\d+\.\d+|:\d""").containsMatchIn(it)) }
        }
    }

    @Test fun reasonsMatchTheFailure() {
        assertEquals("wrong key", probeShortReason(ProbeFailure.KEY_REJECTED))
        assertEquals("no answer", probeShortReason(ProbeFailure.UNREACHABLE))
        assertEquals("no answer", probeShortReason(ProbeFailure.TIMEOUT))
        assertEquals("encryption required", probeShortReason(ProbeFailure.ENCRYPTION_REQUIRED))
        assertEquals("The encryption key is wrong", probeReason(ProbeFailure.KEY_REJECTED))
        assertEquals("The device did not answer", probeReason(ProbeFailure.UNREACHABLE))
        assertEquals("The device requires encryption", probeReason(ProbeFailure.ENCRYPTION_REQUIRED))
    }
}
