package com.kairo.android

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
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
import com.kairo.android.api.ApiMode
import com.kairo.android.api.ApiResult
import com.kairo.android.api.ChatMessage
import com.kairo.android.api.RemoteTaskInfo
import com.kairo.android.api.ServerHealth
import com.kairo.android.control.ActionDispatcher
import com.kairo.android.control.ActionPolicy
import com.kairo.android.control.ActionState
import com.kairo.android.control.ActionStateMachine
import com.kairo.android.control.AiIntentMapper
import com.kairo.android.control.Authorization
import com.kairo.android.control.Confirmation
import com.kairo.android.control.ConversationState
import com.kairo.android.control.ConversationStateMachine
import com.kairo.android.control.KairoExecutionEngine
import com.kairo.android.control.PendingAction
import com.kairo.android.control.SharedPrefsActionPersistence
import com.kairo.android.control.StructuredIntent
import com.kairo.android.control.actions.AlarmTime
import com.kairo.android.control.actions.CalendarReader
import com.kairo.android.control.actions.SimInfo
import com.kairo.android.control.actions.SimPolicy
import com.kairo.android.control.actions.SimSelection
import com.kairo.android.control.context.ContextDecision
import com.kairo.android.control.context.ContextResolver
import com.kairo.android.control.context.DialogueContext
import com.kairo.android.control.context.DialogueContextRules
import com.kairo.android.control.context.DialogueContextStore
import com.kairo.android.control.plan.KairoPlanRunner
import com.kairo.android.control.plan.KairoTaskPlanner
import com.kairo.android.control.plan.PlanControl
import com.kairo.android.control.plan.PlanState
import com.kairo.android.control.plan.PlanStep
import com.kairo.android.control.plan.PlanStepExecutor
import com.kairo.android.control.plan.SharedPrefsPlanPersistence
import com.kairo.android.control.plan.StepResult
import com.kairo.android.control.plan.TaskPlan
import com.kairo.android.control.routines.SharedPrefsRoutineStorage
import com.kairo.android.control.tools.RemotePreferences
import com.kairo.android.control.tools.RemoteTask
import com.kairo.android.control.tools.RemoteTaskGate
import com.kairo.android.control.tools.ToolCall
import com.kairo.android.control.tools.ToolCatalog
import com.kairo.android.control.tools.ToolRisk
import com.kairo.android.memory.EncryptedMemoryBackend
import com.kairo.android.memory.KairoMemory
import com.kairo.android.network.NetworkMonitor
import com.kairo.android.security.ExecutionLimits
import com.kairo.android.security.OperationLog
import com.kairo.android.security.SharedPrefsOperationLogPersistence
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

    private data class PendingCall(
        val action: String,
        val targetName: String,
        val number: String,
        val message: String,
        val repeat: Boolean,
        val fromVoice: Boolean,
        val simSubscriptionId: Int? = null,
        val simLabel: String = ""
    )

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
    private lateinit var simButton: Button
    private lateinit var panelButton: Button
    private lateinit var orbView: CoreOrbView
    private lateinit var voice: VoiceController
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var kairoAI: KairoAI
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var actions: ActionStateMachine
    private lateinit var engine: KairoExecutionEngine
    private lateinit var conversationStore: ConversationStore
    private lateinit var dialogueStore: DialogueContextStore
    private var dialogue = DialogueContext()
    private lateinit var planner: KairoTaskPlanner
    private lateinit var planRunner: KairoPlanRunner
    private lateinit var operationLog: OperationLog
    private lateinit var memory: KairoMemory
    private lateinit var remotePreferences: RemotePreferences
    private var planAuthArmed = false
    private val conversation = ConversationStateMachine()
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val historyLines = ArrayList<String>()
    private val chatMessages = ArrayList<ChatMessage>()
    private var lastReply = ""
    private var processing = false
    private var awaitingMessageFor: String? = null
    private var pendingContactAction: PendingAction? = null
    private var pendingPhoneAction: PendingAction? = null
    private var pendingCalendarAction: PendingAction? = null
    private var pendingCallRequest: PendingCall? = null
    private var pendingCallPermission: PendingCall? = null
    private var awaitingSimCall: PendingCall? = null
    private var awaitingSims: List<SimInfo> = emptyList()
    private var pendingStartSession = false
    private var pendingSimDialog = false
    private var actionJustFinished = false
    private var networkStartedAt = 0L
    private var progressScheduled = false

    private val slowProgress = Runnable {
        if (processing && voice.isSessionActive) {
            voice.speakProgress(getString(R.string.slow_progress))
        }
    }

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
        simButton = findViewById(R.id.simButton)
        panelButton = findViewById(R.id.panelButton)
        orbView = findViewById(R.id.orbView)

        dispatcher = ActionDispatcher(this)
        actions = ActionStateMachine(persistence = SharedPrefsActionPersistence(this))
        engine = KairoExecutionEngine(dispatcher)
        conversationStore = ConversationStore(this)
        dialogueStore = DialogueContextStore(this)
        dialogue = dialogueStore.load()
        planner = KairoTaskPlanner()
        planRunner = KairoPlanRunner(SharedPrefsPlanPersistence(this))
        operationLog = OperationLog(SharedPrefsOperationLogPersistence(this))
        memory = KairoMemory(EncryptedMemoryBackend(this))
        remotePreferences = RemotePreferences(this)
        kairoAI = KairoAI(this)
        restoreConversation()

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
        voice.setSpeechRate(memory.snapshot().voiceRate)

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
        simButton.setOnClickListener { showSimDialog() }
        panelButton.setOnClickListener {
            startActivity(Intent(this, ControlPanelActivity::class.java))
        }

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
        showRestoredNotices()
        renderHistory()
        if (kairoAI.isConfigured()) {
            refreshApiHealth()
        }
        if (intent?.action == ACTION_END_SESSION) {
            endVoiceSession("Sessao terminada.")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_END_SESSION) {
            endVoiceSession("Sessao terminada.")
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
        if (::memory.isInitialized && ::voice.isInitialized) {
            voice.setSpeechRate(memory.snapshot().voiceRate)
        }
        pollRemoteTasksIfAllowed()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(slowProgress)
        networkMonitor.stop()
        if (::voice.isInitialized) voice.destroy()
        KairoVoiceService.stop(this)
        if (::kairoAI.isInitialized) kairoAI.cancel()
        networkExecutor.shutdownNow()
    }

    // ---------- restore and persistence ----------

    private fun restoreConversation() {
        val saved = conversationStore.load()
        if (saved.isEmpty()) return
        chatMessages.addAll(saved)
        for (message in saved) {
            val speaker = if (message.role == "user") "Voce" else "KAIRO"
            historyLines.add("$speaker: ${message.content}")
        }
        lastReply = saved.lastOrNull { it.role == "assistant" }?.content.orEmpty()
        kairoAI.seedHistory(saved)
    }

    private fun showRestoredNotices() {
        val notice = when {
            actions.recoveredInterrupted ->
                "A aplicacao foi reiniciada durante uma acao. Nao repeti a acao automaticamente. Confirme no Android se ficou concluida."
            actions.recoveredExpired ->
                "A confirmacao pendente expirou. Nao executei a acao."
            else -> ""
        }
        if (notice.isNotEmpty()) {
            appendHistory("KAIRO", notice)
            lastReply = notice
        }
        if (actions.hasPendingConfirmation()) {
            val pending = actions.pending
            setStatus("A aguardar confirmacao: ${pending?.action ?: ""}")
            // A plan waiting for authorization before the restart continues
            // with the restored pending confirmation; it is never re-run.
            if (planRunner.plan?.state == PlanState.WAITING_AUTHORIZATION) {
                planAuthArmed = true
                KairoRuntime.taskDescription =
                    (planRunner.plan?.request ?: "tarefa").take(60) + " (aguardar confirmacao)"
            }
        } else if (actions.recoveredExpired &&
            planRunner.plan?.state == PlanState.WAITING_AUTHORIZATION
        ) {
            planRunner.failAuthorization("confirmacao expirou")
            dialogue.lastPlanId = ""
            dialogueStore.save(dialogue)
            KairoRuntime.taskDescription = ""
        }
        if (planRunner.recoveredInterrupted) {
            val notice = planRunner.plan?.error
                ?: "A tarefa foi interrompida. Nao repeti a etapa em curso."
            appendHistory("KAIRO", notice)
            lastReply = notice
            KairoRuntime.taskDescription = ""
        } else if (planRunner.canResume()) {
            val notice = "Uma tarefa ficou por concluir. Diga \"continua a tarefa\" para retomar."
            appendHistory("KAIRO", notice)
            lastReply = notice
            if (dialogue.lastPlanId.isBlank()) {
                dialogue.lastPlanId = planRunner.plan?.id.orEmpty()
                dialogueStore.save(dialogue)
            }
            KairoRuntime.taskDescription = planRunner.plan?.request?.take(80).orEmpty()
        }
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
            endVoiceSession("Sessao terminada.")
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

        awaitingSimCall?.let { call ->
            if (ActionPolicy.classifyConfirmation(clean) == Confirmation.NO) {
                awaitingSimCall = null
                awaitingSims = emptyList()
                actionJustFinished = false
                respond("Chamada cancelada.")
                return
            }
            val chosen = if (ActionPolicy.normalize(clean).contains("outro")) {
                SimPolicy.ordered(awaitingSims).firstOrNull {
                    it.subscriptionId != (dialogue.lastSimSubscriptionId
                        ?: dispatcher.simPreferences.preferredSubscriptionId())
                } ?: awaitingSims.firstOrNull()
            } else {
                SimPolicy.parseChoice(clean, awaitingSims)
            }
            if (chosen == null) {
                respond(SimPolicy.question(awaitingSims))
                return
            }
            val allSims = awaitingSims
            awaitingSimCall = null
            awaitingSims = emptyList()
            requestCallPermissionAndPrepare(
                call.copy(
                    simSubscriptionId = chosen.subscriptionId,
                    simLabel = SimPolicy.label(chosen, allSims)
                )
            )
            return
        }

        // Voice playback commands are handled locally and never clear a
        // pending confirmation by accident.
        if (ActionPolicy.isRepeatCommand(clean)) {
            repeatLastReply()
            return
        }
        if (ActionPolicy.isStopSpeakingCommand(clean) ||
            (ActionPolicy.normalize(clean) == "para" && !actions.hasPendingConfirmation())
        ) {
            voice.interruptSpeaking()
            return
        }
        if (ActionPolicy.isContinueCommand(clean) && !actions.hasPendingConfirmation()) {
            if (planRunner.canResume()) {
                appendHistory("Voce", clean)
                renderHistory()
                resumePlan()
            } else {
                voice.continueSpeaking()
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
                        is Authorization.Confirmed -> executeAndRespond(auth.pending)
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
                    if (planAuthArmed) {
                        planAuthArmed = false
                        planRunner.failAuthorization("autorizacao recusada pelo utilizador")
                        dialogue.lastPlanId = ""
                        dialogueStore.save(dialogue)
                        KairoRuntime.taskDescription = ""
                    }
                    actionJustFinished = false
                    respond("Cancelado. Nao executei a acao.")
                    return
                }
                Confirmation.NONE -> {
                    // A different request replaces the pending confirmation.
                    if (planAuthArmed) {
                        planAuthArmed = false
                        planRunner.cancel()
                        dialogue.lastPlanId = ""
                        dialogueStore.save(dialogue)
                        KairoRuntime.taskDescription = ""
                    }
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

        if (handleContextDecision(clean)) return

        val planParse = planner.plan(clean)
        if (planParse.clarification != null) {
            appendHistory("Voce", clean)
            renderHistory()
            respond(planParse.clarification!!)
            return
        }
        if (planParse.plan != null) {
            appendHistory("Voce", clean)
            renderHistory()
            startPlan(planParse.plan!!, clean)
            return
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
        // After a process restart the Python context is empty. If the user
        // asks how long is left, read the real stored alarms instead of
        // sending the question to the VPS.
        if (result.kind == "ASK_CLARIFICATION" &&
            result.text.startsWith("Quanto tempo falta")
        ) {
            executeDirect("ALARM_REMAINING", "proximo", "")
            return
        }
        if (result.intent in aiIntents) {
            // In the FASE 1 API, let the AI suggest an allowed structured
            // intent first. The local brain already handled every direct
            // command, so this only runs for ambiguous requests.
            val tryAiIntent = result.intent == "AMBIGUA" &&
                kairoAI.isConfigured() && kairoAI.hasToken() &&
                kairoAI.mode() == ApiMode.V1 && networkMonitor.isOnline()
            if (tryAiIntent) {
                requestAiIntent(clean, newTopic = actionJustFinished)
            } else {
                // A general question after an action starts a fresh topic.
                requestAi(clean, newTopic = actionJustFinished)
            }
            return
        }
        actionJustFinished = false
        respond(result.text.ifBlank { getString(R.string.not_understood) })
    }

    private fun handleLocalAction(result: BrainResult) {
        val action = result.action
        if (action == "LIST_TASKS") {
            respond(describeTasks())
            return
        }
        if (action == "CANCEL_TASK") {
            val cancelled = planRunner.cancel()
            dialogue.lastPlanId = ""
            dialogueStore.save(dialogue)
            KairoRuntime.taskDescription = ""
            respond(cancelled.message.ifBlank { "Tarefa cancelada." })
            return
        }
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
            "SET_ALARM", "CANCEL_ALARM", "REPEAT_ALARM",
            "SET_TIMER", "CANCEL_TIMER" -> {
                prepareConfirmation(
                    action = action,
                    target = result.target,
                    message = result.message,
                    fromVoice = voice.isSessionActive,
                    repeat = result.repeat
                )
            }
            "GET_SIM_INFO" -> {
                if (!dispatcher.hasPhoneStatePermission()) {
                    pendingPhoneAction = PendingAction(
                        action = action,
                        target = result.target,
                        message = result.message,
                        repeat = result.repeat,
                        fromVoice = voice.isSessionActive
                    )
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.READ_PHONE_STATE),
                        REQ_PHONE_STATE
                    )
                    return
                }
                executeDirect(action, result.target, result.message, result.repeat)
            }
            "LIST_CALENDAR_EVENTS" -> {
                if (!CalendarReader.hasPermission(this)) {
                    pendingCalendarAction = PendingAction(
                        action = action,
                        target = result.target,
                        message = result.message,
                        repeat = result.repeat,
                        fromVoice = voice.isSessionActive
                    )
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.READ_CALENDAR),
                        REQ_READ_CALENDAR
                    )
                    return
                }
                executeDirect(action, result.target, result.message, result.repeat)
            }
            else -> executeDirect(action, result.target, result.message, result.repeat)
        }
    }

    /**
     * Prepare a confirmation. Calls additionally resolve the SIM and the
     * CALL_PHONE permission before asking the final question.
     */
    private fun prepareConfirmation(
        action: String,
        target: String,
        message: String,
        fromVoice: Boolean,
        repeat: Boolean = false,
        simSubscriptionId: Int? = null,
        simLabel: String = "",
        app: String = ""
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
                        else -> "Confirmas um alarme para as $target?"
                    }
                }
                "CANCEL_ALARM" -> if (target == "todos") {
                    "Quer que eu cancele todos os alarmes criados pelo KAIRO?"
                } else {
                    "Quer que eu cancele o alarme das $target?"
                }
                "REPEAT_ALARM" -> "Quer que eu repita o alarme das $target todos os dias?"
                "SET_TIMER" -> {
                    val seconds = target.toLongOrNull()
                    if (seconds == null || seconds <= 0L) {
                        respond("Nao consegui preparar: duracao invalida.")
                        return
                    }
                    "Quer que eu crie um temporizador de ${formatDuration(seconds)}?"
                }
                "CANCEL_TIMER" -> "Quer que eu cancele o temporizador?"
                else -> "Confirma esta acao?"
            }
            prepareOrRespond(
                PendingAction(
                    action = action,
                    target = target,
                    message = message,
                    repeat = repeat,
                    fromVoice = fromVoice,
                    simSubscriptionId = simSubscriptionId,
                    simLabel = simLabel,
                    app = app
                ),
                question
            )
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
        if (ActionPolicy.normalize(target) != ActionPolicy.normalize(number)) {
            dialogue.lastRecipient = target
        }
        dialogue.lastRecipientNumber = number
        dialogueStore.save(dialogue)
        if (action == "CALL") {
            prepareCallFlow(
                PendingCall(
                    action = action,
                    targetName = target,
                    number = number,
                    message = message,
                    repeat = repeat,
                    fromVoice = fromVoice
                )
            )
            return
        }
        val shown = if (message.length > 160) message.take(160) + "..." else message
        prepareOrRespond(
            PendingAction(
                action = action,
                target = number,
                message = message,
                repeat = repeat,
                fromVoice = fromVoice,
                app = app
            ),
            "Vou preparar uma mensagem para $number: $shown. Confirma?"
        )
    }

    private fun prepareCallFlow(call: PendingCall) {
        if (!dispatcher.hasPhoneStatePermission()) {
            pendingCallRequest = call
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                REQ_PHONE_STATE
            )
            return
        }
        val sims = dispatcher.simManager.activeSims().getOrElse { error ->
            // Permission may have been revoked between check and query.
            respond("Nao consegui ler os SIM: ${error.message ?: "erro"}.")
            return
        }
        when (val selection = SimPolicy.choose(
            sims,
            dispatcher.simPreferences.preferredSubscriptionId()
        )) {
            is SimSelection.NoSim -> respond(selection.message)
            is SimSelection.NeedsChoice -> {
                awaitingSimCall = call
                awaitingSims = selection.sims
                respond(SimPolicy.question(selection.sims))
            }
            is SimSelection.Default -> requestCallPermissionAndPrepare(
                call.copy(
                    simSubscriptionId = null,
                    simLabel = "SIM predefinido do Android"
                )
            )
            is SimSelection.Selected -> requestCallPermissionAndPrepare(
                call.copy(
                    simSubscriptionId = selection.sim.subscriptionId,
                    simLabel = SimPolicy.label(selection.sim, sims)
                )
            )
        }
    }

    private fun requestCallPermissionAndPrepare(call: PendingCall) {
        if (!dispatcher.hasCallPermission()) {
            pendingCallPermission = call
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CALL_PHONE),
                REQ_CALL_PHONE
            )
            return
        }
        prepareCallAction(call)
    }

    private fun prepareCallAction(call: PendingCall) {
        val canCall = dispatcher.hasCallPermission()
        val label = call.simLabel.ifBlank { "SIM predefinido do Android" }
        dialogue.lastSimSubscriptionId = if (canCall) call.simSubscriptionId else null
        dialogue.lastSimLabel = if (canCall) label else ""
        dialogueStore.save(dialogue)
        val question = if (canCall) {
            "Vou ligar para ${call.number} usando $label. Confirma?"
        } else {
            "Sem permissao para ligar directamente. Vou abrir o discador com o numero ${call.number}. Confirma?"
        }
        prepareOrRespond(
            PendingAction(
                action = "CALL",
                target = call.number,
                message = call.message,
                repeat = call.repeat,
                fromVoice = call.fromVoice,
                simSubscriptionId = if (canCall) call.simSubscriptionId else null,
                simLabel = if (canCall) label else ""
            ),
            question
        )
    }

    private fun prepareDialFallback(call: PendingCall) {
        prepareOrRespond(
            PendingAction(
                action = "CALL",
                target = call.number,
                message = call.message,
                repeat = call.repeat,
                fromVoice = call.fromVoice
            ),
            "Sem permissao para ligar directamente. Vou abrir o discador com o numero ${call.number}. Confirma?"
        )
    }

    private fun prepareOrRespond(pending: PendingAction, question: String) {
        if (!actions.prepare(pending) || !actions.awaitConfirmation()) {
            respond("Nao consegui preparar a acao. Tente novamente.")
            return
        }
        respond(question)
        conversation.transition(ConversationState.ACTION_PENDING)
    }

    private fun executeDirect(
        action: String,
        target: String,
        message: String,
        repeat: Boolean = false
    ) {
        executeAndRespond(
            PendingAction(
                action = action,
                target = target,
                message = message,
                repeat = repeat,
                fromVoice = voice.isSessionActive
            )
        )
    }

    private fun executeAndRespond(pending: PendingAction) {
        if (!ActionPolicy.isAllowed(pending.action)) {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.fail()
            }
            actionJustFinished = false
            respond("Nao posso executar essa acao.")
            return
        }
        val intent = StructuredIntent(
            action = pending.action,
            target = pending.target,
            message = pending.message,
            repeat = pending.repeat,
            simSubscriptionId = pending.simSubscriptionId,
            simLabel = pending.simLabel,
            requiresConfirmation = ActionPolicy.requiresConfirmation(pending.action),
            source = if (pending.fromVoice) "voice" else "local",
            app = pending.app
        )
        val startedAt = SystemClock.elapsedRealtime()
        conversation.force(ConversationState.EXECUTING)
        setStatus("A executar...")
        val execution = engine.execute(intent, operationId = pending.id)
        if (actions.state == ActionState.EXECUTING) actions.markVerifying()
        var planNote = ""
        if (planAuthArmed) {
            planAuthArmed = false
            if (execution.success) {
                val after = planRunner.completeAuthorization(planPlanExecutor())
                operationLog.record(
                    "plan",
                    (after.plan?.request ?: "tarefa").take(40),
                    if (after.plan?.state == PlanState.COMPLETED) "OK" else "ERRO",
                    after.message
                )
                dialogue.lastPlanId = if (planRunner.canResume()) {
                    planRunner.plan?.id.orEmpty()
                } else {
                    ""
                }
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                if (after.plan?.state == PlanState.FAILED || after.plan?.state == PlanState.CANCELLED) {
                    planNote = " " + after.message
                }
            } else {
                planRunner.failAuthorization(execution.message)
                dialogue.lastPlanId = ""
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                planNote = " A tarefa parou nesta etapa."
            }
        }
        DialogueContextRules.recordIntent(dialogue, intent, execution.success)
        dialogueStore.save(dialogue)
        operationLog.record(
            "action",
            pending.action,
            if (execution.success) "OK" else "ERRO",
            if (execution.success) "concluida" else execution.message
        )
        if (execution.success) {
            when (pending.action) {
                "OPEN_APP" -> memory.addFavoriteApp(pending.target)
                "PREPARE_MESSAGE" -> {
                    val hint = pending.app.lowercase()
                    if (pending.app.isNotBlank()) {
                        memory.setCommunicationPreference(
                            if (hint in setOf("whatsapp", "zap", "whatsap", "watsap", "whats")) {
                                "whatsapp"
                            } else {
                                "sms"
                            }
                        )
                    }
                }
            }
        }
        val reply = if (execution.success) {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.complete()
            }
            actionJustFinished = true
            execution.message.ifBlank { "Feito." } + planNote
        } else {
            if (actions.state == ActionState.EXECUTING ||
                actions.state == ActionState.VERIFYING
            ) {
                actions.fail()
            }
            actionJustFinished = false
            "Nao consegui, Senhor: ${execution.message}."
        }
        Log.d(
            "KAIRO-TIMING",
            "action ${pending.action}: ${SystemClock.elapsedRealtime() - startedAt}ms"
        )
        conversation.transition(ConversationState.SPEAKING)
        respond(reply)
    }

    private fun respond(text: String) {
        val reply = text.trim().ifEmpty { "Pronto." }
        lastReply = reply
        appendHistory("KAIRO", reply)
        renderHistory()
        conversation.transition(ConversationState.SPEAKING)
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
        scheduleSlowProgress()
        networkExecutor.execute {
            if (kairoAI.mode() == ApiMode.V1) {
                val builder = StringBuilder()
                val result = kairoAI.chatStream(text, context, newTopic) { delta ->
                    builder.append(delta)
                    runOnUiThread {
                        if (progressScheduled) {
                            mainHandler.removeCallbacks(slowProgress)
                            progressScheduled = false
                        }
                        val partial = builder.toString().trim()
                        if (partial.isNotEmpty()) {
                            setStatus("A responder: " + partial.takeLast(60))
                        }
                    }
                }
                runOnUiThread {
                    Log.d(
                        "KAIRO-TIMING",
                        "network stream: ${SystemClock.elapsedRealtime() - networkStartedAt}ms"
                    )
                    finishAi(result, autoRetry = false)
                }
            } else {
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
    }

    private fun requestAiIntent(text: String, newTopic: Boolean) {
        startProcessing(getString(R.string.thinking))
        scheduleSlowProgress()
        networkExecutor.execute {
            val result = kairoAI.intent(text)
            runOnUiThread {
                mainHandler.removeCallbacks(slowProgress)
                progressScheduled = false
                processing = false
                sendButton.isEnabled = true
                val value = (result as? ApiResult.Success)?.value
                val toolCall = value?.takeIf { it.toolName.isNotBlank() }?.let {
                    ToolCall(it.toolName, it.toolArguments)
                }
                if (toolCall != null) {
                    handleAiToolCall(toolCall)
                    return@runOnUiThread
                }
                val mapped = value?.let { AiIntentMapper.map(it) }
                if (mapped != null) {
                    handleAiStructuredIntent(mapped)
                } else {
                    requestAi(text, newTopic)
                }
            }
        }
    }

    private fun handleAiStructuredIntent(intent: StructuredIntent) {
        val validation = engine.validate(intent)
        if (validation != null) {
            respond("Nao consegui executar o pedido da IA: $validation.")
            return
        }
        val needsConfirmation = intent.requiresConfirmation ||
            ActionPolicy.requiresConfirmation(intent.action)
        if (needsConfirmation) {
            if (intent.action == "CALL" || intent.action == "PREPARE_MESSAGE") {
                prepareConfirmation(
                    action = intent.action,
                    target = intent.target,
                    message = intent.message,
                    fromVoice = voice.isSessionActive,
                    repeat = intent.repeat
                )
            } else {
                prepareConfirmation(
                    action = intent.action,
                    target = intent.target,
                    message = intent.message,
                    fromVoice = voice.isSessionActive,
                    repeat = intent.repeat
                )
            }
            return
        }
        if (intent.action == "GET_SIM_INFO" && !dispatcher.hasPhoneStatePermission()) {
            pendingPhoneAction = PendingAction(
                action = intent.action,
                target = intent.target,
                message = intent.message,
                repeat = intent.repeat,
                fromVoice = voice.isSessionActive
            )
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                REQ_PHONE_STATE
            )
            return
        }
        executeAndRespond(
            PendingAction(
                action = intent.action,
                target = intent.target,
                message = intent.message,
                repeat = intent.repeat,
                fromVoice = voice.isSessionActive
            )
        )
    }

    private fun scheduleSlowProgress() {
        if (progressScheduled) return
        progressScheduled = true
        mainHandler.postDelayed(slowProgress, SLOW_PROGRESS_MS)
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
        conversation.transition(ConversationState.THINKING)
        orbView.setMode(OrbMode.THINKING)
    }

    private fun finishAi(result: ApiResult<com.kairo.android.api.ChatReply>, autoRetry: Boolean) {
        mainHandler.removeCallbacks(slowProgress)
        progressScheduled = false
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

    // ---------- KAIRO 3.0: context, plans, tools and remote tasks ----------

    private fun handleContextDecision(clean: String): Boolean {
        val norm = ActionPolicy.normalize(clean)
        val mentionsSim = norm.contains("sim") || norm.contains("cartao")
        val sims = if (mentionsSim && dispatcher.hasPhoneStatePermission()) {
            dispatcher.simManager.activeSims().getOrElse { emptyList() }
        } else {
            emptyList()
        }
        val decision = ContextResolver.resolve(
            clean,
            dialogue,
            sims,
            dispatcher.simPreferences.preferredSubscriptionId()
        )
        when (decision) {
            ContextDecision.None -> return false
            is ContextDecision.Reply -> {
                appendHistory("Voce", clean)
                renderHistory()
                respond(decision.text)
            }
            is ContextDecision.OpenLastApp -> {
                appendHistory("Voce", clean)
                renderHistory()
                executeDirect("OPEN_APP", decision.target, "")
            }
            is ContextDecision.CallLast -> {
                appendHistory("Voce", clean)
                renderHistory()
                prepareConfirmation("CALL", decision.target, "", voice.isSessionActive)
            }
            is ContextDecision.MessageLast -> {
                appendHistory("Voce", clean)
                renderHistory()
                prepareConfirmation(
                    "PREPARE_MESSAGE", decision.target, decision.message, voice.isSessionActive
                )
            }
            is ContextDecision.UseSim -> {
                appendHistory("Voce", clean)
                renderHistory()
                dispatcher.simPreferences.savePreferredSubscriptionId(decision.sim.subscriptionId)
                memory.setPreferredSim(decision.sim.subscriptionId)
                dialogue.lastSimSubscriptionId = decision.sim.subscriptionId
                dialogue.lastSimLabel = decision.label
                dialogueStore.save(dialogue)
                respond("Vou usar ${decision.label} nas chamadas.")
            }
            is ContextDecision.ResumeTask -> {
                appendHistory("Voce", clean)
                renderHistory()
                resumePlan()
            }
            is ContextDecision.CancelTask -> {
                appendHistory("Voce", clean)
                renderHistory()
                val result = planRunner.cancel()
                dialogue.lastPlanId = ""
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                respond(result.message.ifBlank { "Tarefa cancelada." })
            }
        }
        return true
    }

    private fun startPlan(plan: TaskPlan, request: String) {
        if (planRunner.hasUnfinishedPlan()) planRunner.cancel()
        val adopted = planRunner.adopt(plan)
        dialogue.lastPlanId = adopted.id
        dialogue.lastTaskRequest = request
        dialogueStore.save(dialogue)
        KairoRuntime.taskDescription = request.take(80)
        runCurrentPlan()
    }

    private fun resumePlan() {
        if (!planRunner.canResume()) {
            respond("Nao ha tarefa para continuar.")
            return
        }
        KairoRuntime.taskDescription = planRunner.plan?.request?.take(80).orEmpty()
        runCurrentPlan()
    }

    private fun runCurrentPlan() {
        val result = planRunner.run(planPlanExecutor())
        handlePlanRunResult(result)
    }

    private fun handlePlanRunResult(result: com.kairo.android.control.plan.PlanRunResult) {
        val plan = result.plan
        if (plan == null) {
            respond(result.message.ifBlank { "Nao consegui continuar a tarefa." })
            return
        }
        when (plan.state) {
            PlanState.WAITING_AUTHORIZATION -> {
                val step = result.authStep
                if (step == null) {
                    respond(result.message.ifBlank { "Nao consegui preparar a autorizacao." })
                    return
                }
                planAuthArmed = true
                KairoRuntime.taskDescription = plan.request.take(60) + " (aguardar confirmacao)"
                prepareConfirmation(
                    action = step.action,
                    target = step.target,
                    message = step.message,
                    fromVoice = voice.isSessionActive,
                    repeat = step.repeat,
                    app = step.app
                )
            }
            PlanState.COMPLETED -> {
                operationLog.record("plan", plan.request.take(40), "OK", "tarefa concluida")
                dialogue.lastPlanId = ""
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                respond(result.message.ifBlank { "Tarefa concluida." })
            }
            PlanState.FAILED, PlanState.CANCELLED -> {
                operationLog.record("plan", plan.request.take(40), "ERRO", plan.error)
                dialogue.lastPlanId = ""
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                respond(
                    result.message.ifBlank {
                        plan.error.ifBlank { "A tarefa nao foi concluida." }
                    }
                )
            }
            PlanState.RUNNING -> {
                if (planRunner.canResume()) {
                    runCurrentPlan()
                } else {
                    respond(result.message.ifBlank { "Tarefa concluida." })
                }
            }
        }
    }

    private fun planPlanExecutor(): PlanStepExecutor = object : PlanStepExecutor {
        override fun execute(step: PlanStep, control: PlanControl): StepResult {
            if (control.isCancelled()) return StepResult(false, message = "cancelada")
            return when (step.action) {
                "OPEN_APP" -> {
                    val execution = engine.execute(
                        StructuredIntent("OPEN_APP", step.target, source = "plan"),
                        operationId = planRunner.plan?.id.orEmpty() + ":" + step.id
                    )
                    if (execution.success) {
                        dialogue.lastApp = step.target
                        dialogue.lastIntent = "OPEN_APP"
                        dialogueStore.save(dialogue)
                        memory.addFavoriteApp(step.target)
                        StepResult(true, step.target, execution.message)
                    } else {
                        StepResult(false, message = execution.message)
                    }
                }
                "RESOLVE_CONTACT" -> {
                    val resolved = dispatcher.resolveRecipient(step.target)
                    if (resolved.isSuccess) {
                        StepResult(true, resolved.getOrNull().orEmpty(), "")
                    } else {
                        StepResult(
                            false,
                            message = resolved.exceptionOrNull()?.message
                                ?: "contacto nao encontrado"
                        )
                    }
                }
                else -> StepResult(false, message = "etapa ${step.action} nao suportada")
            }
        }
    }

    private fun handleAiToolCall(call: ToolCall) {
        val validation = ToolCatalog.validate(call)
        if (validation != null) {
            respond("Nao posso executar essa ferramenta: $validation.")
            return
        }
        when (call.name) {
            "LIST_TASKS" -> {
                respond(describeTasks())
                return
            }
            "CANCEL_TASK" -> {
                val result = planRunner.cancel()
                dialogue.lastPlanId = ""
                dialogueStore.save(dialogue)
                KairoRuntime.taskDescription = ""
                respond(result.message.ifBlank { "Tarefa cancelada." })
                return
            }
        }
        val intent = ToolCatalog.toIntent(call)
        if (intent == null) {
            respond("Nao posso executar essa ferramenta.")
            return
        }
        handleAiStructuredIntent(intent)
    }

    private fun describeTasks(): String {
        val parts = ArrayList<String>()
        val plan = planRunner.plan
        if (plan != null && (plan.state == PlanState.RUNNING || plan.state == PlanState.WAITING_AUTHORIZATION)) {
            val status = if (plan.state == PlanState.WAITING_AUTHORIZATION) {
                "a aguardar autorizacao"
            } else {
                "em curso"
            }
            parts.add("Tarefa: ${plan.request} ($status)")
        }
        val routines = SharedPrefsRoutineStorage.manager(this).list()
        if (routines.isNotEmpty()) {
            parts.add(
                "Rotinas: " + routines.joinToString("; ") { r ->
                    val whenText = if (r.trigger == com.kairo.android.control.routines.RoutineTrigger.DAILY_TIME) {
                        "as ${r.timeText}"
                    } else {
                        "ao abrir ${r.packageOrApp}"
                    }
                    "${r.name} $whenText (${if (r.enabled) "ativa" else "pausada"})"
                }
            )
        }
        return if (parts.isEmpty()) "Nao ha tarefas nem rotinas ativas." else parts.joinToString(". ") + "."
    }

    private fun pollRemoteTasksIfAllowed() {
        if (!::kairoAI.isInitialized || !::networkMonitor.isInitialized) return
        if (!kairoAI.isConfigured() || !kairoAI.hasToken()) return
        if (kairoAI.mode() != ApiMode.V1 || !networkMonitor.isOnline()) return
        if (!remotePreferences.isEnabled()) return
        networkExecutor.execute {
            val result = kairoAI.pollRemoteTasks()
            if (result is ApiResult.Success) {
                for (task in result.value.take(ExecutionLimits.MAX_REMOTE_TASKS_PER_POLL)) {
                    handleRemoteTask(task)
                }
            }
        }
    }

    private fun handleRemoteTask(task: RemoteTaskInfo) {
        if (remotePreferences.wasExecuted(task.taskId)) return
        val gate = RemoteTaskGate(true, remotePreferences.authorizedTools())
        val remote = RemoteTask(
            taskId = task.taskId,
            fromDeviceId = task.fromDeviceId,
            fromDeviceName = task.fromDeviceName,
            tool = task.tool,
            arguments = task.arguments,
            createdAt = task.createdAt,
            expiresAt = task.expiresAt
        )
        val problem = gate.check(remote, System.currentTimeMillis())
        var success = false
        var message = problem.orEmpty()
        if (problem == null) {
            val intent = ToolCatalog.toIntent(ToolCall(task.tool, task.arguments))
            if (intent == null || intent.action !in ToolCatalog.remoteAllowed) {
                message = "ferramenta remota nao suportada"
            } else {
                val execution = engine.execute(intent, operationId = "remote:" + task.taskId)
                success = execution.success
                message = execution.message
            }
        }
        if (!remotePreferences.markExecuted(task.taskId)) return
        runCatching {
            kairoAI.reportRemoteResult(task.taskId, if (success) "completed" else "failed", message)
        }
        operationLog.record(
            "remote",
            task.tool,
            if (success) "OK" else "ERRO",
            "de ${task.fromDeviceName}: $message"
        )
    }

    // ---------- network and health ----------

    private fun onNetworkChanged(online: Boolean) {
        if (online) {
            if (kairoAI.isConfigured()) {
                refreshApiHealth()
                retryPendingIfPossible()
                pollRemoteTasksIfAllowed()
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
            endVoiceSession("Sessao terminada.")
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

    private fun endVoiceSession(message: String) {
        actions.reset()
        awaitingMessageFor = null
        awaitingSimCall = null
        awaitingSims = emptyList()
        pendingContactAction = null
        pendingPhoneAction = null
        pendingCalendarAction = null
        pendingCallRequest = null
        pendingCallPermission = null
        actionJustFinished = false
        if (planAuthArmed) {
            planAuthArmed = false
            planRunner.failAuthorization("sessao terminada")
        }
        dialogueStore.save(dialogue)
        KairoRuntime.voiceSessionActive = false
        KairoRuntime.taskDescription = ""
        KairoVoiceService.stop(this)
        voice.endSession(message)
        conversation.reset()
    }

    private fun startVoiceSession() {
        pendingStartSession = false
        KairoVoiceService.start(this)
        KairoRuntime.voiceSessionActive = true
        conversation.transition(ConversationState.LISTENING)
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
            KairoRuntime.listeningState = state
            if (state.startsWith("Sessao terminada")) {
                KairoRuntime.voiceSessionActive = false
                KairoVoiceService.stop(this)
            }
            val active = if (::voice.isInitialized) voice.isSessionActive else false
            sessionButton.text = getString(
                if (active) R.string.session_end else R.string.session_start
            )
            val mode = when {
                state.startsWith("A ouvir") -> {
                    val next = if (actions.hasPendingConfirmation()) {
                        ConversationState.ACTION_PENDING
                    } else {
                        ConversationState.LISTENING
                    }
                    conversation.transition(next)
                    OrbMode.LISTENING
                }
                state.startsWith("A pensar") -> {
                    conversation.transition(ConversationState.THINKING)
                    OrbMode.THINKING
                }
                state.startsWith("A falar") -> {
                    conversation.transition(ConversationState.SPEAKING)
                    OrbMode.SPEAKING
                }
                active -> {
                    conversation.transition(ConversationState.LISTENING)
                    OrbMode.LISTENING
                }
                ::networkMonitor.isInitialized && !networkMonitor.isOnline() &&
                    kairoAI.isConfigured() -> {
                    conversation.transition(ConversationState.IDLE)
                    OrbMode.OFFLINE
                }
                else -> {
                    if (conversation.state != ConversationState.ERROR) {
                        conversation.transition(ConversationState.IDLE)
                    }
                    OrbMode.IDLE
                }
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
            REQ_PHONE_STATE -> {
                val call = pendingCallRequest
                val action = pendingPhoneAction
                pendingCallRequest = null
                pendingPhoneAction = null
                if (granted) {
                    if (call != null) prepareCallFlow(call)
                    else if (action != null) executeAndRespond(action)
                    else if (pendingSimDialog) {
                        pendingSimDialog = false
                        showSimDialog()
                    }
                } else {
                    pendingSimDialog = false
                    if (call != null) {
                        respond("Permissao de telefone negada. Vou usar o SIM predefinido do Android.")
                        requestCallPermissionAndPrepare(
                            call.copy(
                                simSubscriptionId = null,
                                simLabel = "SIM predefinido do Android"
                            )
                        )
                    } else if (action != null) {
                        respond("Permissao de telefone negada. Nao posso ler os SIM.")
                    }
                }
            }
            REQ_CALL_PHONE -> {
                val call = pendingCallPermission
                pendingCallPermission = null
                if (call == null) return
                if (granted) prepareCallAction(call)
                else prepareDialFallback(call)
            }
            REQ_READ_CALENDAR -> {
                val action = pendingCalendarAction
                pendingCalendarAction = null
                if (granted && action != null) {
                    executeAndRespond(action)
                } else if (!granted) {
                    respond("Permissao de calendario negada. Nao posso ler os compromissos.")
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
        val clean = text.trim()
        historyLines.add("$speaker: $clean")
        while (historyLines.size > MAX_HISTORY_LINES) historyLines.removeAt(0)
        val role = if (speaker == "Voce") "user" else "assistant"
        chatMessages.add(ChatMessage(role, clean))
        while (chatMessages.size > MAX_PERSISTED_MESSAGES) chatMessages.removeAt(0)
        conversationStore.save(chatMessages)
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

    private fun formatDuration(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        val parts = ArrayList<String>()
        if (hours > 0) parts.add("$hours horas")
        if (minutes > 0) parts.add("$minutes minutos")
        if (seconds > 0 || parts.isEmpty()) parts.add("$seconds segundos")
        return parts.joinToString(" e ")
    }

    // ---------- dialogs ----------

    private fun showSimDialog() {
        if (!dispatcher.hasPhoneStatePermission()) {
            pendingSimDialog = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_PHONE_STATE),
                REQ_PHONE_STATE
            )
            return
        }
        val sims = dispatcher.simManager.activeSims().getOrElse { error ->
            AlertDialog.Builder(this)
                .setTitle("SIM para chamadas")
                .setMessage("Nao consegui ler os SIM: ${error.message ?: "erro"}.")
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val labels = ArrayList<String>()
        labels.add("Perguntar sempre que houver dois SIM")
        labels.add("SIM predefinido do Android")
        for ((index, sim) in sims.withIndex()) {
            labels.add("SIM ${index + 1}: ${sim.displayName} (${sim.carrierName})")
        }
        val preferred = dispatcher.simPreferences.preferredSubscriptionId()
        var checked = when (preferred) {
            null -> 0
            SimPolicy.DEFAULT_SIM -> 1
            else -> sims.indexOfFirst { it.subscriptionId == preferred }.let {
                if (it >= 0) it + 2 else 0
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("SIM para chamadas")
            .setSingleChoiceItems(labels.toTypedArray(), checked) { _, which ->
                checked = which
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Guardar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = when {
                    checked == 0 -> null
                    checked == 1 -> SimPolicy.DEFAULT_SIM
                    else -> sims.getOrNull(checked - 2)?.subscriptionId
                }
                dispatcher.simPreferences.savePreferredSubscriptionId(value)
                memory.setPreferredSim(value)
                status.text = "Preferencia de SIM guardada."
                dialog.dismiss()
            }
        }
        dialog.show()
    }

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
        const val ACTION_END_SESSION = "com.kairo.android.action.END_SESSION"
        private const val REQ_RECORD_AUDIO = 1001
        private const val REQ_READ_CONTACTS = 1002
        private const val REQ_POST_NOTIFICATIONS = 1003
        private const val REQ_PHONE_STATE = 1004
        private const val REQ_CALL_PHONE = 1005
        private const val REQ_READ_CALENDAR = 1006
        private const val MAX_HISTORY_LINES = 80
        private const val MAX_PERSISTED_MESSAGES = 12
        private const val SLOW_PROGRESS_MS = 2500L
    }
}
