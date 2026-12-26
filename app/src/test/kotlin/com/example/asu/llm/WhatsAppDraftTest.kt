package com.example.asu.llm

import com.example.asu.llm.WhatsAppDraft.Route
import org.junit.Assert.*
import org.junit.Test

class WhatsAppDraftTest {
    private val command = "Siapkan pesan WhatsApp untuk Budi, isinya aku sudah sampai"
    private val plan = requireNotNull(LocalCapabilityAdapter.localDraft(command))

    @Test fun localParsingDoesNotTreatPayloadAsInstruction() {
        val input = "$command & 😀 kirim ke @sari"
        val message = SemanticMessageParser.parse(input)
        assertTrue(message.draft)
        assertFalse(RequestedEffect.SEND in SemanticConstraintPolicy.positiveEffects(input))
        assertTrue(RequestedEffect.SEND in SemanticConstraintPolicy.negativeEffects(input))
        assertEquals("Budi", message.recipient)
        assertEquals("aku sudah sampai & 😀 kirim ke @sari", message.payload)
        assertNull(LocalCapabilityAdapter.localDraft("Kirim pesan halo ke @budi"))
    }

    @Test fun permissionAndContacts() {
        assertEquals(Route.UNAVAILABLE, plan.start(false, true))
        assertEquals(Route.MANUAL, plan.start(true, false))
        assertEquals(Route.LOOKUP, plan.start(true, true))
        assertEquals(Route.MANUAL, plan.resolve(plan.choices(listOf("", "abc"))))
        assertEquals(Route.CONFIRM, plan.resolve(plan.choices(listOf("+12025550101"))))
        val options = plan.choices(listOf("+12025550101", "+12025550102"))
        assertEquals(Route.CHOOSE, plan.resolve(options))
        assertEquals("https://wa.me/12025550102?text=aku%20sudah%20sampai", plan.reviewUrl(options[1]))
    }

    @Test fun explicitNumberAndEscaping() {
        val d = requireNotNull(LocalCapabilityAdapter.localDraft(command.replace("Budi", "+12025550101") + " & 😀"))
        assertEquals(Route.CONFIRM, d.start(true, false))
        assertTrue(d.reviewUrl(d.recipient).endsWith("%20%26%20%F0%9F%98%80"))
        assertNull(WhatsAppDraft.number("+12025550101&text=bad"))
        assertNull(WhatsAppDraft.number("+012345678"))
    }
}
