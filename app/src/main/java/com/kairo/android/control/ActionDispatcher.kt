package com.kairo.android.control

import android.content.Context
import com.kairo.android.control.actions.AppLauncher
import com.kairo.android.control.actions.AppRegistry
import com.kairo.android.control.actions.BatteryAction
import com.kairo.android.control.actions.CallAction
import com.kairo.android.control.actions.DateAction
import com.kairo.android.control.actions.MessageSender
import com.kairo.android.control.actions.TimeAction
import org.json.JSONObject

/**
 * Executa apenas as acoes do catalogo do cerebro (brain/tools.py) que tem executor real.
 * Cada ramo devolve uma mensagem pronta a dizer, ou uma falha com o motivo.
 */
class ActionDispatcher(context: Context) {
    private val registry = AppRegistry(context)
    private val appLauncher = AppLauncher(context, registry)
    private val timeAction = TimeAction()
    private val dateAction = DateAction()
    private val batteryAction = BatteryAction(context)
    private val callAction = CallAction(context)
    private val messageSender = MessageSender(context)

    fun execute(action: String, params: JSONObject): Result<String> {
        return when (action) {
            "OPEN_APP" -> {
                val target = params.optString("target")
                appLauncher.launch(target).map { "A abrir $target." }
            }
            "CALL" -> callAction.call(params.optString("phone"), params.optInt("sim_index", -1))
            "SEND_MESSAGE" -> messageSender.send(
                params.optString("channel"), params.optString("phone"), params.optString("text")
            )
            "GET_TIME" -> Result.success(timeAction.currentTime())
            "GET_DATE" -> Result.success(dateAction.currentDate())
            "GET_BATTERY" -> Result.success(batteryAction.currentBattery())
            else -> Result.failure(Exception("acao desconhecida: $action"))
        }
    }
}
