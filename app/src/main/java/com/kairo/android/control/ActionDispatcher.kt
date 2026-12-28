package com.kairo.android.control

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.accessibility.ScreenContextProvider
import com.kairo.android.control.actions.AlarmManagerBackend
import com.kairo.android.control.actions.AlarmOperations
import com.kairo.android.control.actions.AlarmTime
import com.kairo.android.control.actions.AlarmTimerBackend
import com.kairo.android.control.actions.AppLauncher
import com.kairo.android.control.actions.AppRegistry
import com.kairo.android.control.actions.BatteryAction
import com.kairo.android.control.actions.CalendarReader
import com.kairo.android.control.actions.CallController
import com.kairo.android.control.actions.ConnectivityAction
import com.kairo.android.control.actions.ContactResolver
import com.kairo.android.control.actions.DateAction
import com.kairo.android.control.actions.DialerLauncher
import com.kairo.android.control.actions.MediaController
import com.kairo.android.control.actions.MessagingLauncher
import com.kairo.android.control.actions.SettingsController
import com.kairo.android.control.actions.SharedPrefsAlarmStorage
import com.kairo.android.control.actions.SharedPrefsTimerStorage
import com.kairo.android.control.actions.SimManager
import com.kairo.android.control.actions.SimPreferences
import com.kairo.android.control.actions.TimeAction
import com.kairo.android.control.actions.TimerOperations
import com.kairo.android.control.actions.WebSearchAction
import com.kairo.android.control.permissions.PermissionGuard
import com.kairo.android.control.permissions.PermissionPolicy

/**
 * Android implementation of the operation modules. Each branch calls a
 * dedicated module and returns the real result of the official Android API.
 */
class ActionDispatcher(context: Context) : ActionExecutor {
    private val appContext = context.applicationContext
    private val registry = AppRegistry(appContext)
    private val appLauncher = AppLauncher(appContext, registry)
    private val dialer = DialerLauncher(appContext)
    private val messaging = MessagingLauncher(appContext)
    private val alarms = AlarmOperations(
        storage = SharedPrefsAlarmStorage(appContext),
        backend = AlarmManagerBackend(appContext)
    )
    private val timers = TimerOperations(
        storage = SharedPrefsTimerStorage(appContext),
        backend = AlarmTimerBackend(appContext)
    )
    private val contacts = ContactResolver(appContext)
    private val timeAction = TimeAction()
    private val dateAction = DateAction()
    private val batteryAction = BatteryAction(appContext)
    private val guard = PermissionGuard(appContext)
    private val callController = CallController(appContext)
    private val media = MediaController(appContext)
    private val settings = SettingsController(appContext)
    private val connectivity = ConnectivityAction(appContext)
    private val webSearch = WebSearchAction(appContext)

    val simManager = SimManager(appContext)
    val simPreferences = SimPreferences(appContext)

    fun hasContactsPermission(): Boolean = contacts.hasPermission()

    fun hasCallPermission(): Boolean = callController.hasCallPermission()

    fun hasPhoneStatePermission(): Boolean = simManager.hasPermission()

    fun resolveRecipient(target: String): Result<String> = contacts.resolveNumber(target)

    override fun execute(
        action: String,
        target: String,
        message: String,
        repeat: Boolean,
        simSubscriptionId: Int?,
        simLabel: String
    ): Result<String> = executeWithApp(action, target, message, repeat, simSubscriptionId, simLabel, "")

    override fun executeWithApp(
        action: String,
        target: String,
        message: String,
        repeat: Boolean,
        simSubscriptionId: Int?,
        simLabel: String,
        app: String
    ): Result<String> {
        if (!ActionPolicy.isAllowed(action)) {
            return Result.failure(Exception("acao nao permitida: $action"))
        }
        if (!guard.canExecute(action)) {
            return Result.failure(Exception(PermissionPolicy.missingMessage(action)))
        }
        return when (action) {
            "OPEN_APP" -> appLauncher.launch(target)
                .map { "A abrir $target." }
            "CALL" -> {
                if (callController.hasCallPermission()) {
                    callController.placeCall(target, simSubscriptionId, simLabel)
                } else {
                    // Without CALL_PHONE the official dialer is opened and the
                    // user presses the call button. No SIM is changed silently.
                    dialer.dial(target)
                }
            }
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
            "PREPARE_MESSAGE" -> messaging.prepare(target, message, app)
            "LIST_CALENDAR_EVENTS" -> CalendarReader.upcoming(appContext, target.ifBlank { "proximos" })
            "WEB_SEARCH" -> webSearch.search(target)
            "SET_ALARM" -> {
                val parsed = AlarmTime.parse(target)
                    ?: return Result.failure(Exception("hora invalida: $target"))
                alarms.create(parsed.first, parsed.second, repeat)
            }
            "LIST_ALARMS", "GET_ALARM_STATUS" -> alarms.list()
            "ALARM_REMAINING" -> alarms.remaining(target)
            "CANCEL_ALARM" -> alarms.cancel(target.ifBlank { "proximo" })
            "REPEAT_ALARM" -> alarms.repeat(target.ifBlank { "proximo" })
            "SET_TIMER" -> {
                val seconds = target.toLongOrNull()
                    ?: return Result.failure(Exception("duracao invalida: $target"))
                timers.create(seconds)
            }
            "LIST_TIMERS" -> timers.list()
            "CANCEL_TIMER" -> timers.cancel(target)
            "GET_SIM_INFO" -> simManager.describe()
            "OPEN_SETTINGS" -> settings.open(target)
            "SET_VOLUME" -> media.setVolume(target)
            "GET_VOLUME" -> Result.success(media.currentVolume())
            "MEDIA_PLAY" -> media.play()
            "MEDIA_PAUSE" -> media.pause()
            "MEDIA_NEXT" -> media.next()
            "MEDIA_PREVIOUS" -> media.previous()
            "GET_CONNECTIVITY" -> Result.success(connectivity.currentConnectivity())
            else -> Result.failure(Exception("acao desconhecida: $action"))
        }
    }

    private fun performGlobal(globalAction: Int, successText: String): Result<String> {
        val service = KairoAccessibilityService.instance
            ?: return Result.failure(Exception(PermissionPolicy.missingMessage("GO_BACK")))
        return if (service.performGlobalActionSafe(globalAction)) {
            Result.success(successText)
        } else {
            Result.failure(Exception("o Android nao permitiu esta navegacao agora"))
        }
    }
}
