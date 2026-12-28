package com.kairo.android.control

import android.content.Context
import android.accessibilityservice.AccessibilityService
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.accessibility.ScreenContextProvider
import com.kairo.android.control.actions.AlarmManagerBackend
import com.kairo.android.control.actions.AlarmOperations
import com.kairo.android.control.actions.AlarmTime
import com.kairo.android.control.actions.AppLauncher
import com.kairo.android.control.actions.AppRegistry
import com.kairo.android.control.actions.BatteryAction
import com.kairo.android.control.actions.ContactResolver
import com.kairo.android.control.actions.DateAction
import com.kairo.android.control.actions.DialerLauncher
import com.kairo.android.control.actions.MessagingLauncher
import com.kairo.android.control.actions.SharedPrefsAlarmStorage
import com.kairo.android.control.actions.TimeAction
import com.kairo.android.control.permissions.PermissionGuard

class ActionDispatcher(context: Context) {
    private val registry = AppRegistry(context)
    private val appLauncher = AppLauncher(context, registry)
    private val dialer = DialerLauncher(context)
    private val messaging = MessagingLauncher(context)
    private val alarms = AlarmOperations(
        storage = SharedPrefsAlarmStorage(context),
        backend = AlarmManagerBackend(context)
    )
    private val contacts = ContactResolver(context)
    private val timeAction = TimeAction()
    private val dateAction = DateAction()
    private val batteryAction = BatteryAction(context)
    private val guard = PermissionGuard(context)

    fun hasContactsPermission(): Boolean = contacts.hasPermission()

    fun resolveRecipient(target: String): Result<String> = contacts.resolveNumber(target)

    fun execute(
        action: String,
        target: String = "",
        message: String = "",
        repeat: Boolean = false
    ): Result<String> {
        if (!ActionPolicy.isAllowed(action)) {
            return Result.failure(Exception("acao nao permitida: $action"))
        }
        if (!guard.canExecute(action)) {
            return Result.failure(Exception(missingPermissionMessage(action)))
        }
        return when (action) {
            "OPEN_APP" -> appLauncher.launch(target)
                .map { "A abrir $target." }
            "CALL" -> dialer.dial(target)
            "GET_TIME" -> Result.success(timeAction.currentTime())
            "GET_DATE" -> Result.success(dateAction.currentDate())
            "GET_BATTERY" -> Result.success(batteryAction.currentBattery())
            "READ_SCREEN" -> ScreenContextProvider.describeScreen()
            "READ_NOTIFICATIONS" -> KairoNotificationService.describe()
            "GO_BACK" -> performGlobal(
                AccessibilityService.GLOBAL_ACTION_BACK,
                "Voltei atras."
            )
            "GO_HOME" -> performGlobal(
                AccessibilityService.GLOBAL_ACTION_HOME,
                "Voltei ao inicio."
            )
            "PREPARE_MESSAGE" -> messaging.prepare(target, message)
            "SET_ALARM" -> {
                val parsed = AlarmTime.parse(target)
                    ?: return Result.failure(Exception("hora invalida: $target"))
                alarms.create(parsed.first, parsed.second, repeat)
            }
            "LIST_ALARMS" -> alarms.list()
            "ALARM_REMAINING" -> alarms.remaining(target)
            "CANCEL_ALARM" -> alarms.cancel(target.ifBlank { "proximo" })
            "REPEAT_ALARM" -> alarms.repeat(target.ifBlank { "proximo" })
            else -> Result.failure(Exception("acao desconhecida: $action"))
        }
    }

    private fun performGlobal(globalAction: Int, successText: String): Result<String> {
        val service = KairoAccessibilityService.instance
            ?: return Result.failure(Exception(missingPermissionMessage("GO_BACK")))
        return if (service.performGlobalActionSafe(globalAction)) {
            Result.success(successText)
        } else {
            Result.failure(Exception("o Android nao permitiu esta navegacao agora"))
        }
    }

    private fun missingPermissionMessage(action: String): String = when (action) {
        "READ_SCREEN", "GO_BACK", "GO_HOME" ->
            "o servico de acessibilidade nao esta ativo"
        "READ_NOTIFICATIONS" ->
            "o acesso as notificacoes nao esta ativo"
        else -> "permissao em falta"
    }
}
