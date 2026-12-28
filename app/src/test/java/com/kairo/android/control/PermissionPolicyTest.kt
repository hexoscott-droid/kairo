package com.kairo.android.control.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionPolicyTest {
    @Test
    fun screenActionsRequireAccessibility() {
        assertFalse(PermissionPolicy.canExecute("READ_SCREEN", false, true))
        assertFalse(PermissionPolicy.canExecute("GO_BACK", false, true))
        assertFalse(PermissionPolicy.canExecute("GO_HOME", false, true))
        assertTrue(PermissionPolicy.canExecute("READ_SCREEN", true, false))
        assertTrue(PermissionPolicy.canExecute("GO_BACK", true, false))
    }

    @Test
    fun notificationsRequireNotificationAccess() {
        assertFalse(PermissionPolicy.canExecute("READ_NOTIFICATIONS", true, false))
        assertTrue(PermissionPolicy.canExecute("READ_NOTIFICATIONS", false, true))
    }

    @Test
    fun localActionsDoNotNeedAccessibility() {
        assertTrue(PermissionPolicy.canExecute("OPEN_APP", false, false))
        assertTrue(PermissionPolicy.canExecute("GET_TIME", false, false))
        assertTrue(PermissionPolicy.canExecute("SET_ALARM", false, false))
        assertFalse(PermissionPolicy.canExecute("RUN_SHELL", true, true))
    }

    @Test
    fun missingPermissionMessageIsClear() {
        assertTrue(PermissionPolicy.missingMessage("READ_SCREEN").contains("acessibilidade"))
        assertTrue(PermissionPolicy.missingMessage("GO_BACK").contains("acessibilidade"))
        assertTrue(PermissionPolicy.missingMessage("READ_NOTIFICATIONS").contains("notificacoes"))
        assertEquals("permissao em falta", PermissionPolicy.missingMessage("OPEN_APP"))
    }
}
