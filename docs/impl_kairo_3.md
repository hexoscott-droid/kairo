# KAIRO 3.0 — Inteligência avançada e automação

Base: commit `c0d0789` (KAIRO 2.0). Os componentes do 2.0 foram reutilizados:
motor de execução, máquina de estados, persistência, voz, SIM, chamadas,
alarmes, temporizadores e emparelhamento.

## 1. Arquitectura

```
Utilizador (texto/voz)
        │
        ▼
MainActivity ──► ContextResolver / DialogueContextStore   (secção 1)
        │                │
        │                ├─ confirmação / cancelamento pendente (2.0)
        │                ├─ "abre aquela aplicação", "liga-lhe", "usa o outro SIM"
        │                └─ KairoTaskPlanner + KairoPlanRunner + PlanStore (secção 2)
        │
        ├─► cérebro Python local (offline, classifier.py)     (2.0 + comandos 3.0)
        ├─► VPS: /assistant/chat, /chat/stream, /intent, /tool (secção 4)
        │        └─ tool_call estruturado ──► ToolCatalog local (secção 3)
        ├─► ActionDispatcher / KairoExecutionEngine (2.0) ──► APIs Android
        ├─► KairoMemory (AES-GCM + Keystore)                   (secção 5)
        ├─► Rotinas: AlarmManager / acessibilidade            (secção 6)
        ├─► SIM duplo: SimManager / TelecomManager             (secção 7)
        ├─► Voz: streaming + setRate + estado visual          (secção 8)
        ├─► Dispositivos remotos: RemoteTaskGate + polling    (secção 9)
        ├─► ControlPanelActivity (categorias)                 (secção 10)
        └─► SecurityGuards + OperationLog                     (secção 11)
```

O modelo nunca recebe nem devolve código executável. Só propõe nomes de
ferramentas e argumentos. `ToolCatalog` valida no telefone; o servidor valida
outra vez contra a mesma lista fixa.

## 2. O que foi criado

Kotlin, em `app/src/main/java/com/kairo/android/`:

- `control/context/DialogueContext.kt`, `ContextResolver.kt`, `DialogueContextStore.kt`
- `control/plan/KairoTaskPlanner.kt` (planner + runner), `PlanStore.kt`
- `control/tools/ToolCatalog.kt` (31 ferramentas), `RemoteTaskGate.kt`, `RemotePreferences.kt`
- `control/routines/Routines.kt`, `RoutineAndroid.kt`
- `control/actions/CalendarReader.kt`, `WebSearchAction.kt`
- `memory/KairoMemory.kt`, `AndriodMemoryBackend.kt`
- `security/SecurityGuards.kt`
- `ControlPanelActivity.kt`, `KairoRuntime.kt`

Kotlin, alterado:

- `MainActivity.kt`: contexto, planos, ferramentas da IA, streaming, memória, rotinas, remotos, painel, recuperação após reinício.
- `api/ApiModels.kt`, `ApiSettings.kt`, `KairoApiClient.kt`; `ai/KairoAI.kt`: streaming SSE, `tool_call`, remotos, timeouts configuráveis, `request_id`.
- `control/ActionPolicy.kt`, `KairoExecutionEngine.kt`, `ActionStateMachine.kt`, `ActionStateStore.kt`, `ActionDispatcher.kt`, `actions/MessagingLauncher.kt`, `actions/SimManager.kt`, `actions/AlarmBootReceiver.kt`.
- `voice/VoiceContracts.kt`, `VoiceController.kt`, `voice/tts/TextToSpeechManager.kt`.
- `accessibility/KairoAccessibilityService.kt`, `KairoVoiceService.kt`.
- `AndroidManifest.xml`, `res/layout/activity_main.xml`, `res/values/strings.xml`.

Python:

- `prototype/brain/classifier.py`, `generator.py` e cópia igual em `app/src/main/python/kairo_brain/`: comandos locais `LIST_CALENDAR_EVENTS`, `WEB_SEARCH`, `LIST_TASKS`, `CANCEL_TASK`.
- `prototype/tests/test_commands_v7.py`.
- `server/kairo_api/ollama.py` (stream), `store.py` (comandos remotos, `online`), `service.py` (stream, `/assistant/tool`, validação de `tool_call`, injecção, endpoints remotos), `http.py` (SSE).
- `server/tests/test_kairo3.py`, `server/README.md`.

Testes Kotlin novos:

- `app/src/test/java/com/kairo/android/control/ContextResolverTest.kt`
- `KairoTaskPlannerTest.kt`, `ToolCatalogTest.kt`, `MemoryRoutineSecurityTest.kt`
- `app/src/test/java/com/kairo/android/api/KairoStreamClientTest.kt`

## 3. O que funciona (por nível de teste)

| Área | Implementado | Testado em JVM |
|---|---|---|
| Contexto: "faz isso", "continua", "cancela", "abre aquela aplicação", "liga-lhe", "diz-lhe que…", "usa o outro SIM", pergunta em falta | Sim | Sim |
| Planeador: pedido composto → passos ordenados com dependências; para na 1.ª falha e explica; autorização só na etapa sensível | Sim | Sim |
| Runner: timeout por etapa, tentativas só em leitura, cancelamento, at-most-once, restauro após interrupção (`RUNNING` → `FAILED`; `PENDING` retomável) | Sim | Sim |
| Catálogo de 31 ferramentas: nome, descrição, parâmetros, validação, permissões, risco, executor, resultado | Sim | Sim (validação, política, confirmação, lista remota) |
| VPS: SSE, cancelamento, `request_id`, cache idempotente, fallback para chat normal, `/assistant/tool`, `tool_call` no `/intent` | Sim | Servidor testado em Python; cliente HTTPS testado em JVM |
| Memória: voz, SIM preferido, apps/contactos favoritos, preferências, tarefas, rotinas; exportar/importar, apagar, desactivar; recusa dados sensíveis | Sim | Sim (modelo e segurança; backend Android com Keystore não testado em JVM) |
| Rotinas: `REMIND`, `REPORT_AGENDA`, diária por hora, abertura de app; pausar, remover, `lastError` | Sim | Sim (política e manager); AlarmManager/acessibilidade não testados em telefone |
| SIM duplo: estado, operador, escolha, preferência, alternativas, indisponível | Sim | Sim (política 2.0); leitura real dos cartões não testada em telefone |
| Voz: streaming de resposta, velocidade TTS guardada, interrupção (barge-in) e estado visual | Sim | Parcial (contratos/velocidade); STT/TTS reais não testados |
| Dispositivos: lista online/offline, revogar, enviar, polling, resultado, histórico, idempotência, limite local por ferramenta | Sim | Servidor em Python; cliente HTTPS em JVM |
| Segurança: ferramentas fixas, injecção, dados sensíveis, confirmação, log, limites, sessões revogáveis | Sim | Sim (guardas JVM; fluxo remoto no servidor) |
| Painel por categorias: estado, VPS, voz, serviço, SIM, apps, tarefas, histórico, memória, dispositivos, permissões | Sim | Não testado (UI Android) |

## 4. Limitações Android e do ambiente

- Sem telefone físico e sem token Bearer da VPS, não foi possível testar:
  alarmes, notificações, chamadas, TTS/STT, serviço em segundo plano,
  permissões, calendário, rotinas, WhatsApp, acessibilidade nem a UI do painel
  num aparelho real. Também não foi testado contra a VPS real.
- A API Node.js da VPS não está neste repositório. O streaming só responde
  depois de publicar o servidor Python actualizado; até lá a app usa o chat
  normal (fallback 404/405).
- `PREPARE_MESSAGE` com WhatsApp abre `wa.me/<número>?text=...`; o utilizador
  toca em enviar. A app não envia a mensagem sozinha. Se o WhatsApp não existir,
  abre SMS (`smsto:`).
- Confirmação do SIM realmente usado depende do que o Android/operadora expõe.
  A app escolhe o `subscriptionId` e mostra o rótulo, mas não pode garantir
  quando o sistema não informa.
- Pesquisa online abre a pesquisa no navegador (`ACTION_WEB_SEARCH`); não lê
  nem resume resultados.
- Rotinas "quando eu acordar" não detectam o despertar; o utilizador define
  uma hora diária. "Quando abrir a app" depende do serviço de acessibilidade
  activo. Sem permissão de notificações, a rotina guarda `lastError` no painel.
- Revogação de emparelhamento é imediata no servidor. Sessões de token expiram
  em 30 dias (configurável); não há logout forçado de tokens de outro aparelho.
- A IA não pode alterar permissões, regras Android nem ferramentas permitidas.
- `KairoMemory` guarda dados no Keystore do Android; exportar inclui só dados
  não sensíveis e o ficheiro fica à guarda do utilizador.

## 5. Resultados dos testes (execução local)

- `./gradlew --no-daemon testDebugUnitTest`: **152 testes, 0 falhas**.
- `python3 -m unittest discover -s server/tests`: **30 testes, OK**.
- Testes Python do cérebro (`prototype/tests/test_commands_v3..v7.py`,
  `test_classifier_v2.py`): OK, cópias em `app/src/main/python/kairo_brain` iguais.
- `./gradlew --no-daemon assembleDebug`: APK em
  `app/build/outputs/apk/debug/app-debug.apk`.

Testado em JVM: lógica Kotlin acima. Testado no servidor (Python local): SSE,
ferramentas, injecção, remotos. Não testado na VPS real nem em telefone físico.

## 6. Como usar

1. Abrir a app e garantir o emparelhamento/token existentes do KAIRO 2.0.
2. Botão **Painel** no ecrã principal: categorias de estado, tarefas, SIM,
   ferramentas, memória, rotinas, dispositivos, histórico e permissões.
3. Exemplos de pedidos:
   - "Abre o WhatsApp, procura o Joao e prepara uma mensagem a dizer que chego daqui a pouco"
   - "Outra vez" → "abre aquela aplicação" / "liga-lhe" / "diz-lhe que estou a chegar" / "usa o outro SIM"
   - "cancela a tarefa" / "continua a tarefa"
   - "que compromissos tenho hoje" (calendário), "pesquisa o tempo em Maputo" (navegador)
4. Em Dispositivos, activar as ferramentas que o telefone aceita receber de
   outro telefone emparelhado. Por omissão está desligado.
