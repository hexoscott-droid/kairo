package com.kairo.android

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.kairo.android.accessibility.KairoAccessibilityService
import com.kairo.android.accessibility.KairoNotificationService
import com.kairo.android.accessibility.ScreenContextProvider
import com.kairo.android.ai.KairoAI
import com.kairo.android.api.ApiResult
import com.kairo.android.api.ServerHealth
import com.kairo.android.control.ActionDispatcher
import com.kairo.android.control.ActionPolicy
import com.kairo.android.control.ActionState
import com.kairo.android.control.ActionStateMachine
import com.kairo.android.control.Authorization
import com.kairo.android.control.Confirmation
import com.kairo.android.control.PendingAction
import com.kairo.android.control.actions.AlarmTime
import com.kairo.android.network.NetworkMonitor
import com.kairo.android.ui.CoreOrbView
import com.kairo.android.ui.OrbMode
import com.kairo.android.voice.VoiceController
import java.util.concurrent.Executors

data class BrainResult(
    val kind: String,
    val text: String,
    val action: String,
    val target: String,
    val message: String,
    val intent: String,
    val repeat: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var historyText: TextView
    private lateinit var historyScroll: ScrollView
    private lateinit var status: TextView
    private lateinit var apiStatus: TextView
    private lateinit var a11yStatus: TextView
    private lateinit var sendButton: Button
    private lateinit var sessionButton: Button
    private lateinit var repeatButton: Button
    private lateinit var stopButton: Button
    private lateinit var vpsButton: Button
    private lateinit var a11yButton: Button
    private lateinit var orbView: CoreOrbView
    private lateinit var voice: VoiceController
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var kairoAI: KairoAI
    private lateinit var networkMonitor: NetworkMonitor
    private val networkExecutor = Executors.newSingleThreadExecutor()

    private val historyLines = ArrayList<String>()
    private val actions = ActionStateMachine()
    private var lastReply = ""
    private var processing = false
    private var awaitingMessageFor: String? = null
    private var pendingContactAction: PendingAction? = null
    private var pendingStartSession = false
    private var actionJustFinished = false
    private var networkStartedAt = 0L

    private val aiIntents = setOf(
        "CONVERSA",
        "AMBIGUA",
        "PERGUNTA_INFO",
        "PESQUISA",
        "FORA_DE_ESCOPO",
        "CONFIRMACAO_SIM",
        "CONFIRMACAO_NAO"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        setContentView(R.layout.activity_main)

        input = findViewById(R.id.inputText)
        historyText = findViewById(R.id.historyText)
        historyScroll = findViewById(R.id.historyScroll)
        status = findViewById(R.id.statusText)
        apiStatus = findViewById(R.id.apiStatusText)
        a11yStatus = findViewById(R.id.a11yStatusText)
        sendButton = findViewById(R.id.sendButton)
        sessionButton = findViewById(R.id.sessionButton)
        repeatButton = findViewById(R.id.repeatButton)
        stopButton = findViewById(R.id.stopButton)
        vpsButton = findViewById(R.id.vpsButton)
        a11yButton = findViewById(R.id.a11yButton)
        orbView = findViewById(R.id.orbView)

        dispatcher = ActionDispatcher(this)
        kairoAI = KairoAI(this)

        voice = VoiceController(
            context = this,
            onStateChange = { state -> onVoiceState(state) },
            onTranscript = { text ->
                runOnUiThread {
                    input.setText(text)
                    input.setSelection(text.length)
                }
            },
            onTiming = { stage, ms -> Log.d("KAIRO-TIMING", "$stage: ${ms}ms") }
        )
        voice.init()

        networkMonitor = NetworkMonitor(this) { online -> onNetworkChanged(online) }

        sendButton.setOnClickListener { sendTyped() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTyped()
                true
            } else {
                false
            }
        }
        sessionButton.setOnClickListener { toggleSession() }
        repeatButton.setOnClickListener { repeatLastReply() }
        stopButton.setOnClickListener { interruptOrCancel() }
        vpsButton.setOnClickListener { showVpsDialog() }
        a11yButton.setOnClickListener { showAccessibilityDialog() }

        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_POST_NOTIFICATIONS
            )
        }
        apiStatus.text = initialApiStatus()
        updateAccessibilityStatus()
        renderHistory()
        if (kairoAI.isConfigured()) {
            refreshApiHealth()
        }
    }

    override fun onStart() {
        super.onStart()
        networkMonitor.start()
    }

    override fun onStop() {
        networkMonitor.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        updateAccessibilityStatus()
    }

    override fun onDestroy() {
        super.onDestroy()
        networkMonitor.stop()
        voice.destroy()
        kairoAI.cancel()
        networkExecutor.shutdownNow()
    }

    // ---------- conversation flow ----------

    private fun sendTyped() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        handleUserInput(text)
    }

    private fun handleUserInput(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (processing) {
            setStatus(getString(R.string.busy_wait))
            return
        }

        if (ActionPolicy.isEndSessionCommand(clean)) {
            actions.reset()
            awaitingMessageFor = null
            pendingContactAction = null
            actionJustFinished = false
            voice.endSession("Sessao terminada.")
            return
        }

        awaitingMessageFor?.let { recipient ->
            awaitingMessageFor = null
            if (ActionPolicy.classifyConfirmation(clean) == Confirmation.NO) {
                actions.cancel()
                actionJustFinished = false
                respond("Mensagem cancelada.")
            } else {
                prepareConfirmation(
                    action = "PREPARE_MESSAGE",
                    target = recipient,
                    message = clean,
                    fromVoice = voice.isSessionActive
                )
            }
            return
        }

        // Pending actions and confirmations are handled locally, never by
        // the VPS, and a confirmation runs the action at most once.
        val confirmation = ActionPolicy.classifyConfirmation(clean)
        if (actions.hasPendingConfirmation()) {
            when (confirmation) {
                Confirmation.YES -> {
                    when (val auth = actions.authorize()) {
                        is Authorization.Confirmed -> {
                            executeAndRespond(
                                auth.pending.action,
                                auth.pending.target,
                                auth.pending.message,
                                auth.pending.repeat
                            )
                        }
                        is Authorization.Expired -> {
                            actionJustFinished = false
                            respond("A confirmacao expirou. Nao executei a acao.")
                        }
                        Authorization.Ignored -> {
                            respond("Essa acao ja foi tratada.")
                        }
                    }
                    return
                }
                Confirmation.NO -> {
                    actions.cancel()
                    actionJustFinished = false
                    respond("Cancelado. Nao executei a acao.")
                    return
                }
                Confirmation.NONE -> {
                    // A different request replaces the pending confirmation.
                    actions.clearPending()
                }
            }
        } else if (confirmation != Confirmation.NONE) {
            // A repeated confirmation after completion, or a yes/no with no
            // pending action, is answered locally and never executes again.
            val hadOutcome = actions.hasRecentOutcome()
            actions.acknowledgeOutcome()
            actionJustFinished = false
            if (hadOutcome) {
                respond("Essa acao ja foi tratada.")
            } else {
                respond("Nao ha nenhuma acao pendente para confirmar.")
            }
            return
        } else {
            actions.acknowledgeOutcome()
        }

        appendHistory("Voce", clean)
        renderHistory()
        val brainStarted = SystemClock.elapsedRealtime()
        val result = callBrain(clean)
        Log.d("KAIRO-TIMING", "brain: ${SystemClock.elapsedRealtime() - brainStarted}ms")

        if (result.action.isNotEmpty()) {
            handleLocalAction(result)
            return
        }
        if (result.intent in aiIntents) {
            // A general question after an action starts a fresh topic.
            requestAi(clean, newTopic = actionJustFinished)
            return
        }
        actionJustFinished = false
        respond(result.text.ifBlank { getString(R.string.not_understood) })
    }

    private fun handleLocalAction(result: BrainResult) {
        val action = result.action
        if (!ActionPolicy.isAllowed(action)) {
            respond("Nao posso executar essa acao.")
            return
        }
        when (action) {
            "CALL", "PREPARE_MESSAGE" -> {
                if (action == "PREPARE_MESSAGE" && result.message.isBlank()) {
                    awaitingMessageFor = result.target
                    respond("O que devo escrever na mensagem para ${result.target}?")
                    return
                }
                prepareConfirmation(
                    action = action,
                    target = result.target,
                    message = result.message,
                    fromVoice = voice.isSessionActive
                )
            }
            "SET_ALARM", "CANCEL_ALARM", "REPEAT_ALARM" -> {
                prepareConfirmation(
                    action = action,
                    target = result.target,
                    message = result.message,
                    fromVoice = voice.isSessionActive,
                    repeat = result.repeat
                )
            }
            else -> executeAndRespond(action, result.target, result.message, result.repeat)
        }
    }

    /**
     * Resolve the recipient before asking for confirmation. No number is
     * invented: a name is resolved only from the contacts provider.
     */
    private fun prepareConfirmation(
        action: String,
        target: String,
        message: String,
        fromVoice: Boolean,
        repeat: Boolean = false
    ) {
        actionJustFinished = false
        if (action != "CALL" && action != "PREPARE_MESSAGE") {
            val question = when (action) {
                "SET_ALARM" -> {
                    val parsed = AlarmTime.parse(target)
                    if (parsed == null) {
                        respond("Nao consegui preparar: hora invalida.")
                        return
                    }
                    when {
                        AlarmTime.isPassedToday(parsed.first, parsed.second) ->
                            "As $target ja passaram hoje. Quer que eu crie o alarme para amanha as $target?"
                        repeat -> "Quer que eu crie o alarme todos os dias as $target?"
                        else -> "Quer que eu crie o alarme as $target?"
                    }
                }
                "CANCEL_ALARM" -> if (target == "todos") {
                    "Quer que eu cancele todos os alarmes criados pelo KAIRO?"
                } else {
                    "Quer que eu cancele o alarme das $target?"
                }
                "REPEAT_ALARM" -> "Quer que eu repita o alarme das $target todos os dias?"
                else -> "Confirma esta acao?"
            }
            val pending = PendingAction(
                action = action,
                target = target,
                message = message,
                repeat = repeat,
                fromVoice = fromVoice
            )
            if (!actions.prepare(pending) || !actions.awaitConfirmation()) {
                respond("Nao consegui preparar a acao. Tente novamente.")
                return
            }
            respond(question)
            return
        }
        val resolved = dispatcher.resolveRecipient(target)
        if (resolved.isFailure) {
            val error = resolved.exceptionOrNull()?.message ?: "destinatario invalido"
            if (error.contains("permissao", ignoreCase = true) &&
                !dispatcher.hasContactsPermission()
            ) {
                pendingContactAction = PendingAction(
                    action = action,
                    target = target,
                    message = message,
                    repeat = repeat,
                    fromVoice = fromVoice
                )
                setStatus(getString(R.string.contacts_permission_needed))
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.READ_CONTACTS),
                    REQ_READ_CONTACTS
                )
                return
            }
            respond("Nao consegui preparar: $error.")
            return
        }
        val number = resolved.getOrNull() ?: target
        val question = if (action == "CALL") {
            "Vou abrir o discador com o numero $number. Confirma?"
        } else {
            val shown = if (message.length > 160) message.take(160) + "..." else message
            "Vou preparar uma mensagem para $number: $shown. Confirma?"
        }
        val pending = PendingAction(
            action = action,
            target = number,
            message = message,
            repeat = repeat,
            fromVoice = fromVoice
        )
        if (!actions.prepare(pending) || !actions.awaitConfirmation()) {
            respond("Nao consegui preparar a acao. Tente novamente.")
            return
        }
        respond(question)
    }

    private fun executeAndRespond(
        action: String,
        target: String,
        message: String,
        repeat: Boolean = false
    ) {
        if (!ActionPolicy.isAllowed(action)) {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.fail()
            }
            actionJustFinished = false
            respond("Nao posso executar essa acao.")
            return
        }
        val started = SystemClock.elapsedRealtime()
        val execution = dispatcher.execute(action, target, message, repeat)
        if (actions.state == ActionState.EXECUTING) actions.markVerifying()
        val reply = if (execution.isSuccess) {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.complete()
            }
            actionJustFinished = true
            execution.getOrNull() ?: "Feito."
        } else {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.fail()
            }
            actionJustFinished = false
            "Nao consegui, Senhor: ${execution.exceptionOrNull()?.message ?: "erro"}."
        }
        Log.d(
            "KAIRO-TIMING",
            "action $action: ${SystemClock.elapsedRealtime() - started}ms"
        )
        respond(reply)
    }

    private fun respond(text: String) {
        val reply = text.trim().ifEmpty { "Pronto." }
        lastReply = reply
        appendHistory("KAIRO", reply)
        renderHistory()
        voice.reply(reply)
    }

    private fun requestAi(text: String, newTopic: Boolean = false) {
        if (!kairoAI.isConfigured() || !kairoAI.hasToken()) {
            actionJustFinished = false
            respond(getString(R.string.ai_not_configured_reply))
            return
        }
        // Screen context is attached only when the user asks about the screen.
        val context = if (newTopic) null else screenContextFor(text)
        if (!networkMonitor.isOnline()) {
            kairoAI.deferChat(text, context, newTopic)
            actionJustFinished = false
            setApiStatus(getString(R.string.api_offline))
            respond(getString(R.string.ai_offline_queued))
            return
        }
        actionJustFinished = false
        networkStartedAt = SystemClock.elapsedRealtime()
        startProcessing(getString(R.string.thinking))
        networkExecutor.execute {
            val result = kairoAI.chat(text, context, newTopic)
            runOnUiThread {
                Log.d(
                    "KAIRO-TIMING",
                    "network: ${SystemClock.elapsedRealtime() - networkStartedAt}ms"
                )
                finishAi(result, autoRetry = false)
            }
        }
    }

    private fun screenContextFor(text: String): String? {
        if (!ScreenContextProvider.shouldAttachContext(text)) return null
        if (!KairoAccessibilityService.isEnabled(this)) return null
        return ScreenContextProvider.contextSummary()
    }

    private fun startProcessing(stateText: String) {
        processing = true
        sendButton.isEnabled = false
        setStatus(stateText)
        orbView.setMode(OrbMode.THINKING)
    }

    private fun finishAi(result: ApiResult<com.kairo.android.api.ChatReply>, autoRetry: Boolean) {
        processing = false
        sendButton.isEnabled = true
        when (result) {
            is ApiResult.Success -> {
                setApiStatus(getString(R.string.api_online))
                val reply = result.value.reply.trim().ifBlank { "Resposta vazia da VPS." }
                if (autoRetry) {
                    lastReply = reply
                    appendHistory("KAIRO", reply)
                    renderHistory()
                    if (voice.isSessionActive) {
                        voice.reply(reply)
                    } else {
                        setStatus(getString(R.string.connection_restored_reply))
                        orbView.setMode(OrbMode.IDLE)
                    }
                } else {
                    respond(reply)
                }
            }
            is ApiResult.Failure -> {
                when (result.code) {
                    "CANCELLED" -> {
                        voice.resumeAfterCancel()
                    }
                    "NETWORK_ERROR" -> {
                        setApiStatus(getString(R.string.api_offline))
                        respond(getString(R.string.ai_offline_queued))
                    }
                    "UNAUTHORIZED" -> {
                        setApiStatus(getString(R.string.api_not_paired))
                        respond(getString(R.string.ai_unauthorized_reply))
                    }
                    "BUSY" -> {
                        setStatus(getString(R.string.busy_wait))
                    }
                    "VALIDATION_ERROR", "INVALID_REQUEST" -> {
                        respond(
                            "A VPS rejeitou o pedido: " +
                                result.message.ifBlank { "formato invalido" }
                        )
                    }
                    "AI_UNAVAILABLE" -> {
                        respond(getString(R.string.ai_unavailable_reply))
                    }
                    "RATE_LIMITED" -> {
                        respond(result.message.ifBlank { getString(R.string.ai_unavailable_reply) })
                    }
                    else -> {
                        respond("Erro da VPS: ${result.message.ifBlank { "erro desconhecido" }}")
                    }
                }
            }
        }
    }

    // ---------- network and health ----------

    private fun onNetworkChanged(online: Boolean) {
        if (online) {
            if (kairoAI.isConfigured()) {
                refreshApiHealth()
                retryPendingIfPossible()
            }
        } else {
            if (kairoAI.isConfigured()) {
                setApiStatus(getString(R.string.api_offline))
            }
            if (kairoAI.isConfigured() && !voice.isSessionActive && !processing) {
                orbView.setMode(OrbMode.OFFLINE)
            }
        }
    }

    private fun retryPendingIfPossible() {
        if (processing || !networkMonitor.isOnline() || !kairoAI.hasPendingRetry()) return
        startProcessing(getString(R.string.reconnecting))
        networkExecutor.execute {
            val result = kairoAI.retryPendingChat()
            runOnUiThread {
                if (result == null) {
                    processing = false
                    sendButton.isEnabled = true
                    setStatus(getString(R.string.status_ready))
                } else {
                    finishAi(result, autoRetry = true)
                }
            }
        }
    }

    private fun initialApiStatus(): String = when {
        !kairoAI.isConfigured() -> getString(R.string.api_not_configured)
        kairoAI.hasToken() -> getString(R.string.api_checking)
        else -> getString(R.string.api_not_paired)
    }

    private fun setApiStatus(text: String) {
        runOnUiThread { apiStatus.text = text }
    }

    private fun healthStatusText(health: ServerHealth): String {
        return if (health.aiAvailable) {
            getString(R.string.api_online)
        } else {
            getString(R.string.api_degraded)
        }
    }

    private fun refreshApiHealth() {
        setApiStatus(getString(R.string.api_checking))
        networkExecutor.execute {
            when (val result = kairoAI.health()) {
                is ApiResult.Success -> setApiStatus(healthStatusText(result.value))
                is ApiResult.Failure -> setApiStatus(
                    getString(R.string.api_offline) + ": " + result.message
                )
            }
        }
    }

    // ---------- voice ----------

    private fun toggleSession() {
        if (voice.isSessionActive) {
            actions.reset()
            awaitingMessageFor = null
            pendingContactAction = null
            actionJustFinished = false
            voice.endSession("Sessao terminada.")
            return
        }
        if (!hasAudioPermission()) {
            pendingStartSession = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQ_RECORD_AUDIO
            )
            return
        }
        startVoiceSession()
    }

    private fun startVoiceSession() {
        pendingStartSession = false
        voice.startSession { text -> handleUserInput(text) }
    }

    private fun repeatLastReply() {
        if (processing) {
            setStatus(getString(R.string.busy_wait))
            return
        }
        if (lastReply.isBlank()) {
            setStatus(getString(R.string.nothing_to_repeat))
            return
        }
        voice.repeatReply(lastReply)
    }

    private fun interruptOrCancel() {
        if (processing) {
            processing = true
            setStatus(getString(R.string.cancelling))
            kairoAI.cancel()
        } else {
            voice.interruptSpeaking()
        }
    }

    private fun onVoiceState(state: String) {
        runOnUiThread {
            status.text = state
            val active = if (::voice.isInitialized) voice.isSessionActive else false
            sessionButton.text = getString(
                if (active) R.string.session_end else R.string.session_start
            )
            val mode = when {
                state.startsWith("A ouvir") -> OrbMode.LISTENING
                state.startsWith("A pensar") -> OrbMode.THINKING
                state.startsWith("A falar") -> OrbMode.SPEAKING
                active -> OrbMode.LISTENING
                ::networkMonitor.isInitialized && !networkMonitor.isOnline() &&
                    kairoAI.isConfigured() -> OrbMode.OFFLINE
                else -> OrbMode.IDLE
            }
            orbView.setMode(mode)
        }
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_RECORD_AUDIO -> {
                if (granted) {
                    if (pendingStartSession) startVoiceSession()
                    else status.text = "Permissao concedida."
                } else {
                    pendingStartSession = false
                    status.text = "Permissao de microfone necessaria."
                }
            }
            REQ_READ_CONTACTS -> {
                val pending = pendingContactAction
                pendingContactAction = null
                if (granted && pending != null) {
                    prepareConfirmation(
                        pending.action,
                        pending.target,
                        pending.message,
                        pending.fromVoice,
                        pending.repeat
                    )
                } else if (!granted) {
                    respond("Permissao de contactos negada. Indique o numero directamente.")
                }
            }
        }
    }

    // ---------- local brain ----------

    private fun callBrain(text: String): BrainResult {
        return try {
            val py = Python.getInstance()
            val pipeline = py.getModule("kairo_brain.pipeline")
            val filesDir = this.filesDir.absolutePath
            val result = pipeline.callAttr("handle_for_android", text, filesDir)
            fun field(name: String): String = result.callAttr("get", name)?.toString() ?: ""
            BrainResult(
                kind = field("kind"),
                text = field("text"),
                action = field("action"),
                target = field("target"),
                message = field("message"),
                intent = field("intent"),
                repeat = field("repeat").lowercase() == "true"
            )
        } catch (e: Exception) {
            BrainResult("ERROR", "Falha: ${e.message}", "", "", "", "")
        }
    }

    // ---------- history and status ----------

    private fun appendHistory(speaker: String, text: String) {
        historyLines.add("$speaker: ${text.trim()}")
        while (historyLines.size > MAX_HISTORY_LINES) historyLines.removeAt(0)
    }

    private fun renderHistory() {
        historyText.text = if (historyLines.isEmpty()) {
            getString(R.string.history_empty)
        } else {
            historyLines.joinToString("\n\n")
        }
        historyScroll.post { historyScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setStatus(text: String) {
        runOnUiThread { status.text = text }
    }

    private fun updateAccessibilityStatus() {
        val screen = if (KairoAccessibilityService.isEnabled(this)) "ativa" else "inativa"
        val notifications = if (KairoNotificationService.isEnabled(this)) "ativo" else "inativo"
        a11yStatus.text = getString(R.string.a11y_status_format, screen, notifications)
    }

    // ---------- dialogs ----------

    private fun showVpsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
        }
        val urlInput = EditText(this).apply {
            hint = getString(R.string.api_url_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(kairoAI.baseUrl())
            isSingleLine = true
        }
        val keyInput = EditText(this).apply {
            hint = getString(R.string.api_key_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        container.addView(urlInput)
        container.addView(keyInput)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.api_dialog_title)
            .setMessage(R.string.api_dialog_help)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.connect, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = urlInput.text.toString().trim()
                val key = keyInput.text.toString().trim()
                if (url.isEmpty()) {
                    urlInput.error = getString(R.string.api_url_required)
                    return@setOnClickListener
                }
                if (!url.startsWith("https://", ignoreCase = true)) {
                    urlInput.error = getString(R.string.api_https_required)
                    return@setOnClickListener
                }
                setApiStatus(getString(R.string.api_connecting))
                networkExecutor.execute {
                    when (val result = kairoAI.pair(url, key)) {
                        is ApiResult.Success -> {
                            setApiStatus(healthStatusText(result.value))
                            runOnUiThread {
                                keyInput.setText("")
                                dialog.dismiss()
                            }
                        }
                        is ApiResult.Failure -> setApiStatus(
                            getString(R.string.api_pair_failed) + ": " + result.message
                        )
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showAccessibilityDialog() {
        val screen = if (KairoAccessibilityService.isEnabled(this)) "ativa" else "inativa"
        val notifications = if (KairoNotificationService.isEnabled(this)) "ativo" else "inativo"
        val message = "Leitura do ecra: $screen.\n" +
            "Acesso as notificacoes: $notifications.\n\n" +
            "Ative estes servicos nas definicoes do Android para o KAIRO poder ler " +
            "o ecra e as notificacoes autorizadas. O KAIRO so le quando pedir."
        AlertDialog.Builder(this)
            .setTitle(R.string.accessibility)
            .setMessage(message)
            .setPositiveButton(R.string.open_accessibility_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton(R.string.open_notification_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val REQ_RECORD_AUDIO = 1001
        private const val REQ_READ_CONTACTS = 1002
        private const val REQ_POST_NOTIFICATIONS = 1003
        private const val MAX_HISTORY_LINES = 80
    }
}
