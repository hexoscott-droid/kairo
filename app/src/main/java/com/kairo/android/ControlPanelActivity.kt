package com.kairo.android

import android.Manifest
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.ai.KairoAI
import com.kairo.android.api.ApiMode
import com.kairo.android.api.ApiResult
import com.kairo.android.control.ActionDispatcher
import com.kairo.android.control.actions.CalendarReader
import com.kairo.android.control.actions.SimPolicy
import com.kairo.android.control.routines.Routine
import com.kairo.android.control.routines.RoutineAction
import com.kairo.android.control.routines.RoutinePolicy
import com.kairo.android.control.routines.RoutineTrigger
import com.kairo.android.control.routines.SharedPrefsRoutineStorage
import com.kairo.android.control.tools.RemotePreferences
import com.kairo.android.control.tools.ToolCatalog
import com.kairo.android.memory.EncryptedMemoryBackend
import com.kairo.android.memory.KairoMemory
import com.kairo.android.security.OperationLog
import com.kairo.android.security.SharedPrefsOperationLogPersistence
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Control panel organised by categories. It reads real state from Android
 * (permissions, SIM, service) and from the KAIRO modules (memory, routines,
 * operation log, paired devices). It does not run actions by itself.
 */
class ControlPanelActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private lateinit var kairoAI: KairoAI
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var memory: KairoMemory
    private lateinit var operationLog: OperationLog
    private lateinit var remotePreferences: RemotePreferences
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kairoAI = KairoAI(this)
        dispatcher = ActionDispatcher(this)
        memory = KairoMemory(EncryptedMemoryBackend(this))
        operationLog = OperationLog(SharedPrefsOperationLogPersistence(this))
        remotePreferences = RemotePreferences(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.kairo_bg))
            isFillViewport = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        scroll.addView(content)
        setContentView(scroll)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun refresh() {
        content.removeAllViews()
        val title = TextView(this).apply {
            text = "Painel KAIRO 3.0"
            textSize = 22f
            setTextColor(ContextCompat.getColor(context, R.color.kairo_cyan))
            setPadding(0, 0, 0, dp(10))
        }
        content.addView(title)
        addStatusSection()
        addTasksSection()
        addSimSection()
        addToolsSection()
        addMemorySection()
        addRoutinesSection()
        addDevicesSection()
        addHistorySection()
        addPermissionsSection()
    }

    private fun addSection(title: String): LinearLayout {
        val header = TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.kairo_cyan))
            setPadding(0, dp(14), 0, dp(4))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        content.addView(header)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(box)
        return box
    }

    private fun bodyText(text: String = ""): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(ContextCompat.getColor(context, R.color.kairo_text))
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun addStatusSection() {
        val box = addSection("1. Estado")
        val state = bodyText(buildString {
            append("KAIRO: aplicacao ativa\n")
            append("Sessao de voz: ${if (KairoRuntime.voiceSessionActive) "ativa" else "inativa"}\n")
            append("Servico em primeiro plano: ${if (KairoVoiceService.running) "ativo" else "inativo"}\n")
            append("Estado da escuta: ${KairoRuntime.listeningState}\n")
            append("VPS: ${if (kairoAI.isConfigured()) "configurada" else "nao configurada"}")
            if (kairoAI.isConfigured()) append(" (${if (kairoAI.hasToken()) "com token" else "sem token"}, ${kairoAI.mode().name})")
        })
        box.addView(state)
        if (kairoAI.isConfigured() && kairoAI.hasToken()) {
            executor.execute {
                when (val result = kairoAI.health()) {
                    is ApiResult.Success -> runOnUiThread {
                        if (!isFinishing) {
                            val status = if (result.value.aiAvailable) "ligada, IA disponivel" else "ligada, IA indisponivel"
                            state.text = state.text.toString().replace(
                                Regex("VPS: configurada.*"),
                                "VPS: $status (${kairoAI.mode().name})"
                            )
                        }
                    }
                    is ApiResult.Failure -> runOnUiThread {
                        if (!isFinishing) {
                            state.text = state.text.toString() + "\nVPS agora: ${result.message}"
                        }
                    }
                }
            }
        }
    }

    private fun addTasksSection() {
        val box = addSection("2. Tarefas e rotinas")
        box.addView(bodyText("Tarefa em curso: ${KairoRuntime.taskDescription.ifBlank { "nenhuma" }}"))
        val routines = SharedPrefsRoutineStorage.manager(this).list()
        val running = routines.count { it.enabled }
        box.addView(bodyText("Rotinas: $running ativas de ${routines.size}"))
        for (routine in routines) {
            val whenText = if (routine.trigger == RoutineTrigger.DAILY_TIME) {
                "${routine.timeText} (${RoutinePolicy.describeDays(routine.daysMask)})"
            } else {
                "ao abrir ${routine.packageOrApp}"
            }
            val actionText = if (routine.action == RoutineAction.REMIND) routine.text else "agenda de hoje"
            val error = if (routine.lastError.isNotBlank()) " | ultimo erro: ${routine.lastError}" else ""
            box.addView(bodyText("${routine.name}: $whenText -> $actionText [${if (routine.enabled) "ativa" else "pausada"}]$error"))
        }
    }

    private fun addSimSection() {
        val box = addSection("3. SIM")
        val text = if (!dispatcher.hasPhoneStatePermission()) {
            "Sem permissao READ_PHONE_STATE. Use o botao SIM no ecra principal."
        } else {
            dispatcher.simManager.activeSims().fold(
                onSuccess = { sims ->
                    SimPolicy.status(sims, dispatcher.simPreferences.preferredSubscriptionId())
                },
                onFailure = { "Nao consegui ler os SIM: ${it.message ?: "erro"}." }
            )
        }
        box.addView(bodyText(text))
    }

    private fun addToolsSection() {
        val box = addSection("4. Aplicacoes e ferramentas integradas")
        val catalog = ToolCatalog.all
        val high = catalog.count { it.requiresConfirmation }
        box.addView(bodyText("${catalog.size} ferramentas permitidas ($high com confirmacao obrigatoria)."))
        box.addView(bodyText("Ferramentas: " + catalog.joinToString(", ") { it.name }))
        val snapshot = memory.snapshot()
        box.addView(bodyText("Apps favoritas: ${snapshot.favoriteApps.joinToString(", ").ifBlank { "nenhuma" }}"))
        box.addView(bodyText("Contactos favoritos: ${snapshot.favoriteContacts.joinToString(", ") { it.name }.ifBlank { "nenhum" }}"))
        box.addView(bodyText("Preferencia de comunicacao: ${snapshot.communicationPreference}"))
    }

    private fun addMemorySection() {
        val box = addSection("5. Memoria")
        val snapshot = memory.snapshot()
        box.addView(bodyText(
            "Estado: ${if (snapshot.enabled) "ativa" else "desativada"}\n" +
                "Velocidade da voz: ${snapshot.voiceRate}\n" +
                "Apps favoritas: ${snapshot.favoriteApps.size} | Contactos favoritos: ${snapshot.favoriteContacts.size}\n" +
                "Rotinas autorizadas: ${snapshot.authorizedRoutines.size} | Contexto de tarefas: ${snapshot.taskContext.size}\n" +
                "SIM preferido na memoria: ${snapshot.preferredSimId ?: "nao definido"}\n" +
                "Nao guarda senhas, PINs, OTPs nem dados de cartao."
        ))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Exportar") { showExportDialog() })
        row.addView(button("Importar") { showImportDialog() })
        box.addView(row)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(button(if (snapshot.enabled) "Desactivar" else "Activar") {
            memory.setEnabled(!snapshot.enabled)
            Toast.makeText(this, if (snapshot.enabled) "Memoria desativada." else "Memoria ativada.", Toast.LENGTH_SHORT).show()
            refresh()
        })
        row2.addView(button("Apagar dados") { confirmClearMemory() })
        box.addView(row2)
        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row3.addView(button("Voz mais lenta") {
            memory.setVoiceRate((memory.snapshot().voiceRate - 0.15f).coerceAtLeast(0.5f))
            refresh()
        })
        row3.addView(button("Voz mais rapida") {
            memory.setVoiceRate((memory.snapshot().voiceRate + 0.15f).coerceAtMost(2.0f))
            refresh()
        })
        box.addView(row3)
    }

    private fun showExportDialog() {
        val json = memory.exportJson()
        AlertDialog.Builder(this)
            .setTitle("Exportar configuracoes")
            .setMessage(json)
            .setPositiveButton("Copiar") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("KAIRO memoria", json))
                Toast.makeText(this, "Copiado. Guarde num local seguro.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showImportDialog() {
        val input = EditText(this).apply {
            hint = "Cole aqui a configuracao exportada"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
        }
        AlertDialog.Builder(this)
            .setTitle("Importar configuracoes")
            .setView(input)
            .setPositiveButton("Importar") { _, _ ->
                val result = memory.importJson(input.text.toString())
                Toast.makeText(
                    this,
                    if (result.isSuccess) "Memoria restaurada." else "Configuracao invalida.",
                    Toast.LENGTH_SHORT
                ).show()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmClearMemory() {
        AlertDialog.Builder(this)
            .setTitle("Apagar memoria")
            .setMessage("Apaga preferencias, favoritos e contexto de tarefas guardados. Nao apaga o token da VPS.")
            .setPositiveButton("Apagar") { _, _ ->
                memory.clear()
                Toast.makeText(this, "Memoria apagada.", Toast.LENGTH_SHORT).show()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addRoutinesSection() {
        val box = addSection("6. Rotinas")
        box.addView(bodyText("Lembretes diarios e ao abrir uma app. Nunca faz chamadas, mensagens ou pagamentos."))
        box.addView(button("Nova rotina") { showNewRoutineDialog() })
        val manager = SharedPrefsRoutineStorage.manager(this)
        val routines = manager.list()
        if (routines.isEmpty()) {
            box.addView(bodyText("Nenhuma rotina criada."))
            return
        }
        for (routine in routines) {
            val whenText = if (routine.trigger == RoutineTrigger.DAILY_TIME) {
                "todos os dias as ${routine.timeText}"
            } else {
                "ao abrir ${routine.packageOrApp}"
            }
            box.addView(bodyText("${routine.name}: $whenText"))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(button(if (routine.enabled) "Pausar" else "Ativar") {
                val result = manager.setEnabled(routine.id, !routine.enabled)
                if (result.isFailure) {
                    Toast.makeText(this, result.exceptionOrNull()?.message ?: "Falhou", Toast.LENGTH_SHORT).show()
                }
                refresh()
            })
            row.addView(button("Remover") {
                manager.remove(routine.id)
                refresh()
            })
            box.addView(row)
        }
    }

    private fun showNewRoutineDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }
        val nameInput = EditText(this).apply { hint = "Nome (ex: Tarefas do dia)" }
        val triggerSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@ControlPanelActivity,
                android.R.layout.simple_spinner_item,
                listOf("Hora diaria", "Ao abrir uma app")
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        val timeInput = EditText(this).apply {
            hint = "Hora HH:mm (rotina diaria)"
            inputType = InputType.TYPE_CLASS_DATETIME
        }
        val appInput = EditText(this).apply {
            hint = "App ou pacote (ex: whatsapp)"
        }
        val actionSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@ControlPanelActivity,
                android.R.layout.simple_spinner_item,
                listOf("Lembrete", "Agenda de hoje")
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        val textInput = EditText(this).apply {
            hint = "Texto do lembrete"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        container.addView(nameInput)
        container.addView(triggerSpinner)
        container.addView(timeInput)
        container.addView(appInput)
        container.addView(actionSpinner)
        container.addView(textInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Nova rotina")
            .setView(ScrollView(this).apply { addView(container) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Guardar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val daily = triggerSpinner.selectedItemPosition == 0
                val action = if (actionSpinner.selectedItemPosition == 0) {
                    RoutineAction.REMIND
                } else {
                    RoutineAction.REPORT_AGENDA
                }
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) {
                    nameInput.error = "Indique um nome"
                    return@setOnClickListener
                }
                val minutes = if (daily) RoutinePolicy.parseTime(timeInput.text.toString()) else null
                if (daily && minutes == null) {
                    timeInput.error = "Use HH:mm"
                    return@setOnClickListener
                }
                if (!daily && appInput.text.toString().trim().isEmpty()) {
                    appInput.error = "Indique a aplicacao"
                    return@setOnClickListener
                }
                val text = textInput.text.toString().trim().ifBlank {
                    if (action == RoutineAction.REPORT_AGENDA) "Agenda de hoje" else ""
                }
                val routine = Routine(
                    name = name,
                    trigger = if (daily) RoutineTrigger.DAILY_TIME else RoutineTrigger.APP_OPENED,
                    timeMinutes = minutes,
                    packageOrApp = if (daily) "" else appInput.text.toString().trim(),
                    action = action,
                    text = text,
                    daysMask = Routine.ALL_DAYS,
                    enabled = true,
                    authorizedByUser = true
                )
                val result = SharedPrefsRoutineStorage.manager(this@ControlPanelActivity).add(routine)
                if (result.isFailure) {
                    Toast.makeText(
                        this@ControlPanelActivity,
                        result.exceptionOrNull()?.message ?: "Nao consegui guardar a rotina.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    dialog.dismiss()
                    refresh()
                }
            }
        }
        dialog.show()
    }

    private fun addDevicesSection() {
        val box = addSection("7. Dispositivos emparelhados")
        val remoteText = bodyText(
            "Tarefas remotas recebidas: ${if (remotePreferences.isEnabled()) "ativadas" else "desativadas"}. " +
                "Ferramentas autorizadas: ${remotePreferences.authorizedTools().joinToString(", ").ifBlank { "nenhuma" }}"
        )
        box.addView(remoteText)
        val remoteRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        remoteRow.addView(button(if (remotePreferences.isEnabled()) "Desactivar remotas" else "Ativar remotas") {
            remotePreferences.setEnabled(!remotePreferences.isEnabled())
            refresh()
        })
        remoteRow.addView(button("Autorizar ferramentas") { showRemoteToolsDialog() })
        box.addView(remoteRow)
        val pairingRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pairingRow.addView(button("Criar codigo") { showCreatePairingDialog() })
        pairingRow.addView(button("Aprovar codigo") { showApprovePairingDialog() })
        box.addView(pairingRow)
        val devices = bodyText("A consultar dispositivos...")
        box.addView(devices)
        val liveRemote = bodyText("")
        box.addView(liveRemote)
        loadDevices(devices, liveRemote)
    }

    private fun loadDevices(devices: TextView, liveRemote: TextView) {
        if (!kairoAI.isConfigured() || !kairoAI.hasToken() || kairoAI.mode() != ApiMode.V1) {
            devices.text = "VPS privada (/api/v1) nao configurada. O emparelhamento precisa dela."
            return
        }
        executor.execute {
            val pairings = kairoAI.listPairings()
            val history = kairoAI.remoteHistory()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                when (pairings) {
                    is ApiResult.Success -> {
                        if (pairings.value.isEmpty()) {
                            devices.text = "Nenhum dispositivo emparelhado."
                        } else {
                            devices.text = pairings.value.joinToString("\n") { p ->
                                val peer = p.peerDeviceName.ifBlank { p.peerDeviceId }.ifBlank { "desconhecido" }
                                val status = when (p.status) {
                                    "active" -> if (p.online) "ativo, online" else "ativo, offline"
                                    "pending" -> "pendente"
                                    "revoked" -> "revogado"
                                    else -> p.status
                                }
                                "Dispositivo: $peer (${p.peerDeviceId.ifBlank { "id desconhecido" }}) | $status | ${p.pairingId}"
                            }
                        }
                    }
                    is ApiResult.Failure -> devices.text = "Nao consegui listar: ${pairings.message}"
                }
                when (history) {
                    is ApiResult.Success -> {
                        if (history.value.isEmpty()) {
                            liveRemote.text = "Historico remoto: vazio."
                        } else {
                            liveRemote.text = "Historico remoto:\n" + history.value.take(5).joinToString("\n") { h ->
                                "${h.direction}: ${h.tool} ${h.fromDeviceName} -> ${h.toDeviceName} [${h.status}] ${h.resultMessage.take(60)}"
                            }
                        }
                    }
                    is ApiResult.Failure -> liveRemote.text = "Historico remoto indisponivel: ${history.message}"
                }
                addRevokeButtons(devices, pairings)
            }
        }
    }

    private fun addRevokeButtons(devices: TextView, pairings: ApiResult<List<com.kairo.android.api.PairingInfo>>) {
        // Revocation buttons are added after the device list, once per active pairing.
        if (pairings !is ApiResult.Success) return
        val parent = devices.parent as? LinearLayout ?: return
        for (p in pairings.value.filter { it.status == "active" }) {
            parent.addView(button("Revogar ${p.peerDeviceName.ifBlank { p.peerDeviceId }}") {
                executor.execute {
                    val result = kairoAI.revokePairing(p.pairingId)
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            if (result is ApiResult.Success && result.value) "Dispositivo revogado." else "Nao consegui revogar.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            })
        }
    }

    private fun showRemoteToolsDialog() {
        val tools = ToolCatalog.remoteAllowed.toList()
        val selected = BooleanArray(tools.size) { tools[it] in remotePreferences.authorizedTools() }
        AlertDialog.Builder(this)
            .setTitle("Ferramentas remotas autorizadas")
            .setMultiChoiceItems(tools.toTypedArray(), selected) { _, which, checked ->
                selected[which] = checked
            }
            .setPositiveButton("Guardar") { _, _ ->
                remotePreferences.setAuthorizedTools(
                    tools.filterIndexed { index, _ -> selected[index] }.toSet()
                )
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCreatePairingDialog() {
        if (!kairoAI.isConfigured() || !kairoAI.hasToken()) {
            Toast.makeText(this, "Configure a VPS privada primeiro.", Toast.LENGTH_LONG).show()
            return
        }
        executor.execute {
            val result = kairoAI.createPairingRequest()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                when (result) {
                    is ApiResult.Success -> AlertDialog.Builder(this)
                        .setTitle("Codigo de emparelhamento")
                        .setMessage(
                            "Codigo: ${result.value.code}\n\n" +
                                "Valido por 10 minutos e so pode ser usado uma vez. " +
                                "Introduza-o no outro telefone, na opcao Aprovar codigo."
                        )
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                    is ApiResult.Failure -> Toast.makeText(
                        this, "Falhou: ${result.message}", Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showApprovePairingDialog() {
        val input = EditText(this).apply {
            hint = "Codigo de 6 digitos"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Aprovar emparelhamento")
            .setMessage("Introduza o codigo mostrado no outro telefone.")
            .setView(input)
            .setPositiveButton("Aprovar") { _, _ ->
                val code = input.text.toString().trim()
                if (!Regex("^\\d{6}$").matches(code)) {
                    Toast.makeText(this, "Codigo invalido.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                executor.execute {
                    val result = kairoAI.approvePairing(code)
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            if (result is ApiResult.Success) "Dispositivo emparelhado." else "Falhou: ${(result as ApiResult.Failure).message}",
                            Toast.LENGTH_LONG
                        ).show()
                        refresh()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addHistorySection() {
        val box = addSection("8. Historico de operacoes")
        val records = operationLog.recent(12)
        if (records.isEmpty()) {
            box.addView(bodyText("Nenhuma operacao registada."))
            return
        }
        val format = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT)
        box.addView(bodyText(records.joinToString("\n") { r ->
            "${format.format(Date(r.timestamp))} | ${r.kind} | ${r.name} | ${r.status} | ${r.detail}"
        }))
        box.addView(button("Limpar historico") {
            operationLog.clear()
            refresh()
        })
    }

    private fun addPermissionsSection() {
        val box = addSection("9. Permissoes")
        val permissions = listOf(
            "Microfone" to Manifest.permission.RECORD_AUDIO,
            "Contactos" to Manifest.permission.READ_CONTACTS,
            "Chamadas" to Manifest.permission.CALL_PHONE,
            "Telefone/SIM" to Manifest.permission.READ_PHONE_STATE,
            "Calendario" to Manifest.permission.READ_CALENDAR,
            "Notificacoes" to Manifest.permission.POST_NOTIFICATIONS
        )
        val lines = ArrayList<String>()
        for ((label, permission) in permissions) {
            val granted = ContextCompat.checkSelfPermission(this, permission) ==
                PackageManager.PERMISSION_GRANTED
            lines.add("$label: ${if (granted) "concedida" else "negada"}")
        }
        lines.add("Leitura do ecra: ${if (KairoAccessibilityService.isEnabled(this)) "ativa" else "inativa"}")
        lines.add("Acesso a notificacoes: ${if (KairoNotificationService.isEnabled(this)) "ativo" else "inativo"}")
        lines.add("Calendario lido pelo KAIRO: ${if (CalendarReader.hasPermission(this)) "sim" else "sem permissao"}")
        val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (alarm.canScheduleExactAlarms()) "permitidos" else "nao permitidos (alarmes podem atrasar)"
        } else {
            "permitidos"
        }
        lines.add("Alarmes exactos: $exact")
        box.addView(bodyText(lines.joinToString("\n")))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Definicoes da app") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        })
        row.addView(button("Acessibilidade") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        row.addView(button("Notificacoes") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        box.addView(row)
    }

    private fun button(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 12f
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun unused(view: View) {}
}
