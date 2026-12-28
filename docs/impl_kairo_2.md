# KAIRO 2.0 — Arquitectura implementada

## 1. Motor central de execução

`control/KairoExecutionEngine.kt` recebe `StructuredIntent` (do cérebro local ou do
mapeador de intenções da IA), valida acção e parâmetros, atribui um id único de
operação e executa através de `ActionDispatcher` (porta `ActionExecutor`). O mesmo
id nunca executa duas vezes (`DUPLICATE`). O sucesso só é devolvido quando o módulo
Android confirma a operação; texto da IA não conta como prova.

`control/AiIntentMapper.kt` converte apenas intenções permitidas (`OPEN_APP`, `CALL`,
`SEND_MESSAGE` → `PREPARE_MESSAGE`, `READ_NOTIFICATIONS`, `GET_TIME`, `GET_DATE`,
`GET_BATTERY`, `OPEN_SETTINGS`, `SET_VOLUME`). Intenções desconhecidas ou não
suportadas devolvem `null`.

## 2. Conversação e persistência

- `control/ConversationStateMachine.kt`: `IDLE`, `LISTENING`, `THINKING`,
  `ACTION_PENDING`, `EXECUTING`, `SPEAKING`, `ERROR`.
- `control/ActionStateMachine.kt`: `IDLE`, `PREPARED`, `WAITING_CONFIRMATION`,
  `EXECUTING`, `VERIFYING`, `COMPLETED`, `FAILED`, `CANCELLED`. Cada acção tem um
  `id` único. `authorize()` só executa uma vez; confirmação repetida é ignorada.
- `control/ActionStateStore.kt`: persiste o estado pendente em armazenamento privado.
  Depois de reiniciar o processo: uma confirmação pendente válida continua; uma
  confirmação expirada é cancelada; uma acção que estava `EXECUTING`/`VERIFYING`
  passa a `FAILED` e nunca é repetida automaticamente.
- `ConversationStore.kt`: guarda as últimas 12 mensagens para retomar a conversa;
  `KairoAI.seedHistory` recarrega-as no historial enviado à VPS.

## 3. Voz

- `VoiceController` mantém sessão contínua com um toque, mede STT/TTS e ignora
  callbacks antigos.
- `VoiceController.looksLikeEcho` filtra a própria voz do KAIRO; um segundo
  reconhecedor (`VoiceInput.startBargeIn`) detecta fala do utilizador durante a
  resposta e interrompe o TTS.
- `repeatReply`, `interruptSpeaking` e `continueSpeaking` (repete a última resposta
  desde o início). `speakProgress` fala um estado curto quando a VPS demora.
- `KairoVoiceService`: serviço em primeiro plano com notificação persistente e
  acção "Terminar sessão", tipo `microphone`. O Android pode terminar o serviço ou
  retirar o microfone; o KAIRO não promete escuta permanente.
- A API da VPS devolve a resposta completa em JSON; não há streaming de tokens.

## 4. Módulos Android

- Apps: `AppRegistry`, `AppLauncher`.
- Contactos: `ContactResolver`.
- Chamadas/SIM: `SimManager`, `SimPreferences`, `CallController` (SubscriptionManager,
  TelecomManager, `placeCall` com `PhoneAccountHandle`; sem permissão `CALL_PHONE`
  abre o discador oficial). Escolha de SIM por voz/texto ou no botão SIM; preferência
  guardada; confirmação mostra número e SIM.
- Alarmes: `AlarmOperations`, `AlarmTime`, `AlarmManagerBackend`, `AlarmReceiver`,
  `AlarmBootReceiver`; o instante real fica guardado (`triggerAtMillis`). Alarmes
  únicos terminados deixam de aparecer; repetição diária recalcula; "quanto falta"
  usa o relógio do sistema.
- Temporizadores: `TimerOperations`, `AlarmTimerBackend`, `TimerReceiver`; também
  persistentes e recuperados no arranque.
- Notificações: `KairoNotificationService`.
- Acessibilidade: `KairoAccessibilityService`, `ScreenContextProvider`.
- Multimédia: `MediaController` (volume e teclas de media oficiais).
- Definições: `SettingsController` (abre ecrãs oficiais; não altera interruptores
  protegidos).
- Bateria/conectividade: `BatteryAction`, `ConnectivityAction`.

## 5. VPS e emparelhamento

- Historial validado por `ChatHistoryBuilder` (1..12 mensagens, papéis válidos,
  última do utilizador, resumo do contexto antigo); retry único sem histórico em
  `VALIDATION_ERROR`; erros de rede/timeout tratados.
- Servidor: rotas `/api/v1/pairing/request`, `/approve`, `/revoke` e `GET
  /api/v1/pairing`. Código de 6 dígitos, hash guardado, uso único, validade 600 s,
  limite de tentativas, aprovação pelo segundo dispositivo e revogação por qualquer
  lado. Cliente Android: `createPairingRequest`, `approvePairing`, `listPairings`,
  `revokePairing`.

## 6. Limites reais do Android

- Sem telefone físico e sem token da VPS neste ambiente, não foi possível confirmar
  AlarmManager/Notificação, chamada real, TTS/STT reais, serviço em primeiro plano
  em segundo plano, nem o chat autenticado com Gemma.
- Alarmes exactos dependem de `canScheduleExactAlarms()`; o fallback é
  `setAndAllowWhileIdle` (pode atrasar).
- O serviço em primeiro plano mantém a sessão enquanto a actividade está viva em
  segundo plano; se o Android matar o processo ou o serviço, a sessão termina.
- O emparelhamento prepara a relação segura; ainda não existe execução remota de
  acções entre telefones.
- A interrupção por voz durante a fala depende do reconhecedor do telefone; a
  filtragem de eco reduz falsos disparos, mas não substitui cancelamento de eco do
  hardware.
