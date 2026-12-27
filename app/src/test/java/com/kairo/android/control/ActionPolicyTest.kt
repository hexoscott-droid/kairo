package com.kairo.android.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPolicyTest {
    @Test
    fun onlyFixedActionsAreAllowed() {
        assertTrue(ActionPolicy.isAllowed("OPEN_APP"))
        assertTrue(ActionPolicy.isAllowed("READ_SCREEN"))
        assertTrue(ActionPolicy.isAllowed("READ_NOTIFICATIONS"))
        assertTrue(ActionPolicy.isAllowed("GO_BACK"))
        assertTrue(ActionPolicy.isAllowed("GO_HOME"))
        assertTrue(ActionPolicy.isAllowed("PREPARE_MESSAGE"))
        assertTrue(ActionPolicy.isAllowed("SET_ALARM"))
        assertFalse(ActionPolicy.isAllowed("RUN_SHELL"))
        assertFalse(ActionPolicy.isAllowed("EXECUTE_KOTLIN"))
        assertFalse(ActionPolicy.isAllowed(""))
    }

    @Test
    fun messageAndCallNeedConfirmation() {
        assertTrue(ActionPolicy.requiresConfirmation("CALL"))
        assertTrue(ActionPolicy.requiresConfirmation("PREPARE_MESSAGE"))
        assertFalse(ActionPolicy.requiresConfirmation("OPEN_APP"))
        assertFalse(ActionPolicy.requiresConfirmation("READ_SCREEN"))
    }

    @Test
    fun confirmationWordsIgnoreCaseAndAccents() {
        assertTrue(ActionPolicy.isYes("SIM"))
        assertTrue(ActionPolicy.isYes("  confirma "))
        assertFalse(ActionPolicy.isYes("não"))
        assertTrue(ActionPolicy.isNo("não"))
        assertTrue(ActionPolicy.isNo("CANCELAR"))
        assertFalse(ActionPolicy.isYes("abre o whatsapp"))
    }

    @Test
    fun endSessionCommandsAreExplicit() {
        assertTrue(ActionPolicy.isEndSessionCommand("terminar sessão"))
        assertTrue(ActionPolicy.isEndSessionCommand("ENCERRA A SESSAO"))
        assertTrue(ActionPolicy.isEndSessionCommand("sair do kairo"))
        assertFalse(ActionPolicy.isEndSessionCommand("abrir sessao"))
        assertFalse(ActionPolicy.isEndSessionCommand("ola"))
    }

    @Test
    fun alarmTimeParsingRejectsInvalidValues() {
        assertEquals(Pair(7, 30), ActionPolicy.parseAlarmTime("07:30"))
        assertEquals(Pair(23, 59), ActionPolicy.parseAlarmTime("23:59"))
        assertNotNull(ActionPolicy.parseAlarmTime("0:00"))
        assertNull(ActionPolicy.parseAlarmTime("24:00"))
        assertNull(ActionPolicy.parseAlarmTime("12:60"))
        assertNull(ActionPolicy.parseAlarmTime("sete e meia"))
        assertEquals("07:05", ActionPolicy.formatAlarmTime(7, 5))
    }
}
