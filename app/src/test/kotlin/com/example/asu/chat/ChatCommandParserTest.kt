package com.example.asu.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCommandParserTest {
    @Test
    fun detectApproveAndReject() {
        assertTrue(ChatCommandParser.isApproveCmd("setuju"))
        assertTrue(ChatCommandParser.isApproveCmd("setuju task_123"))
        assertTrue(ChatCommandParser.isApproveCmd("YA SETUJU"))
        assertFalse(ChatCommandParser.isApproveCmd("tidak"))
        
        assertTrue(ChatCommandParser.isRejectCmd("tolak"))
        assertTrue(ChatCommandParser.isRejectCmd("batal req_1"))
        assertFalse(ChatCommandParser.isRejectCmd("ok"))
    }

    @Test
    fun detectStatusCommands() {
        assertTrue(ChatCommandParser.isTermuxStatusCmd("status termux"))
        assertTrue(ChatCommandParser.isTermuxStatusCmd("jobs termux"))
        assertFalse(ChatCommandParser.isTermuxStatusCmd("termux ls"))
        
        assertTrue(ChatCommandParser.isPlannerStatusCmd("status planner"))
        assertTrue(ChatCommandParser.isPlannerStatusCmd("rencana"))
        assertFalse(ChatCommandParser.isPlannerStatusCmd("buat rencana"))
    }

    @Test
    fun detectRegularMessage() {
        assertTrue(ChatCommandParser.isRegularMessage("buka whatsapp"))
        assertFalse(ChatCommandParser.isRegularMessage("setuju"))
        assertFalse(ChatCommandParser.isRegularMessage("status planner"))
    }
}
