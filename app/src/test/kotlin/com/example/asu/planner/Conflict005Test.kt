package com.example.asu.planner

import org.junit.Assert.assertFalse
import org.junit.Test

class Conflict005Test {
    @Test fun descriptiveInternationalConflict() {
        val proof = ConversationProof("+12025550101")
        proof.header("+12025550101", "Nomor: +1 202-555-0102", true)
        assertFalse(proof.matches("halo", "halo", true))
    }
}
