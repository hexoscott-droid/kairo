# KAIRO — Integração da IA, voz contínua, acessibilidade e comandos seguros

## Estado

Implementado e compilado localmente. Testes automáticos passaram. Ainda não foi testado num telefone real nem contra a VPS real com Gemma 3 4B.

## O que foi implementado

### 1. Cliente HTTP e motor de conversa

- `KairoApiClient` suporta dois modos, detectados por `GET /health`:
  - **API simples da VPS** (Node/Express): `GET /health` e `POST /api/chat` com `Authorization: Bearer TOKEN`, corpo `{"messages":[...]}`, resposta `{reply, model, done}`.
  - **API privada da FASE 1** (`/api/v1/...`), preservada como alternativa quando `/health` devolve 404.
- Histórico de conversa (até 16 mensagens) enviado como `messages` com papéis `user`/`assistant`; contexto local de conversa mantido em `KairoAI`.
- Interface não bloqueia: pedidos correm em thread separada.
- Timeout de ligação 10 s e de leitura 90 s.
- Cancelamento real: o botão **Interromper** desliga a ligação HTTPS activa e cancela o pedido.
- Erros HTTP e erros de rede tratados com mensagens próprias; token inválido (401) é limpo.
- Evita pedidos duplicados: só um pedido em curso; segundo pedido é recusado com aviso.
- Reconexão: `NetworkMonitor` observa a rede; quando volta, testa `/health` e retenta o último chat pendente com o mesmo `X-Request-Id`. Pedidos pendentes ficam só em memória; acções nunca são repetidas automaticamente.
- O botão **VPS** pede URL HTTPS e token Bearer (API simples) ou chave de registo (API `/api/v1`). Detecta o modo automaticamente. Aceita 127.0.0.1 apenas como configuração local; não existe endereço de produção no código.

### 2. Conversação por voz contínua

- Botão principal **Iniciar sessão** / **Terminar sessão**: um toque inicia a sessão.
- Depois de cada resposta, o KAIRO volta a ouvir automaticamente, sem novo toque no microfone.
- Detecção de pausa pelo reconhecedor do Android (fim de fala + resultados; tempos de silêncio pedidos ao motor).
- **Interromper**: para a fala do KAIRO e volta a ouvir; se estiver a pensar, cancela o pedido e volta a ouvir.
- **Repetir**: repete a última resposta.
- Terminar sessão por voz: “terminar sessão”, “encerrar sessão”, “fim da sessão”, “sair do Kairo”, “desliga o Kairo”, entre outras.
- STT em `pt-PT` (fallback on-device → padrão do sistema já existente mantido). TTS tenta `pt-MZ`, depois `pt-PT`, depois `pt`, depois idioma padrão.
- Três erros seguidos de voz terminam a sessão para evitar ciclos infinitos; MIC só é usado durante a escuta visível. `RECORD_AUDIO` é pedida em tempo de execução.

### 3. Acessibilidade

- `KairoAccessibilityService`: lê a árvore real da janela activa, identifica aplicação, janela, botões, campos, opções e textos, e é notificado de mudanças de ecrã.
- `KairoNotificationService`: lê notificações autorizadas (máximo 20 em memória, mostra as 5 mais recentes).
- `SensitiveTextFilter`: exclui palavras-passe, PIN, OTP, CVV, IBAN, cartão, tokens e chaves; campos editáveis nunca enviam o texto escrito; campos de senha são omitidos.
- `ScreenContextProvider`: só envia contexto ao modelo em perguntas explícitas sobre o ecrã; resume até 10 elementos reais, sem coordenadas inventadas.
- “Lê o ecrã”, “onde estou”, “lê as notificações” funcionam sem rede.
- Botão **Acessibilidade** abre as definições de leitura do ecrã e de acesso às notificações e mostra o estado actual.

### 4. Comandos locais seguros

Lista fixa em `ActionPolicy.ALLOWED`; o modelo não executa Kotlin, shell nem acções arbitrárias.

| Pedido em português | Acção interna | Notas |
|---|---|---|
| abrir aplicação | `OPEN_APP` | tabela de apps existente |
| ler ecrã | `READ_SCREEN` | árvore de acessibilidade real |
| ler notificações | `READ_NOTIFICATIONS` | só notificações autorizadas |
| voltar | `GO_BACK` | serviço de acessibilidade activo |
| ir para o início | `GO_HOME` | serviço de acessibilidade activo |
| preparar mensagem | `PREPARE_MESSAGE` | SMS com destinatário e texto pré-preenchidos |
| preparar chamada | `CALL` | discador com número; nomes resolvidos por contactos |
| criar alarme | `SET_ALARM` | abre relógio com hora pré-preenchida |
| consultar hora / data / bateria | `GET_TIME` / `GET_DATE` / `GET_BATTERY` | já existente |

- Mensagens e chamadas exigem confirmação: o KAIRO lê o destinatário e o conteúdo, pergunta “Confirma?” e só executa após “sim/confirmo”. “não/cancelar” cancela.
- O número de um contacto só é usado se existir na lista de contactos (permissão `READ_CONTACTS` pedida quando necessária). Sem permissão, pede o número directamente.
- Mensagem: anuncia “preparada na aplicação de SMS” e pede para confirmar o envio no ecrã; nunca diz “enviada”.
- Chamada: anuncia “discador aberto” e pede para tocar em ligar; nunca diz “ligada”.
- Alarme: anuncia “preparado” e pede confirmação no relógio.
- O cérebro Python local foi estendido em `classifier.py`, `generator.py` e `pipeline.py` (cópia da app e protótipo) com estes comandos.

### 5. Interface cósmica

- Fundo escuro em gradiente azul/violeta, núcleo luminoso com órbitas e planetas animados (`CoreOrbView`), estados: inativo, a ouvir, a pensar, a falar, offline.
- Estado da VPS, estado da sessão de voz, estado de acessibilidade, histórico de conversa com scroll, indicador de processamento, botões Enviar, Iniciar/Terminar sessão, Repetir, Interromper, VPS e Acessibilidade.
- Tema Material3 escuro; cores azul, violeta e ciano.

### 6. Segurança

- HTTPS obrigatório no cliente; redireccionamentos desactivados; validação de certificados não é desactivada no código de produção.
- Token guardado cifrado com AES-GCM; chave no Android Keystore (`SecureTokenStore`). Nunca em texto simples, nunca no código, nunca em logs.
- Diálogo VPS usa campo de palavra-passe e limpa o campo após ligação.
- `allowBackup` existente mantido. O token só é enviado ao servidor configurado; mudar de URL limpa o token antigo.
- Sem credenciais no código; o certificado PKCS12 em `app/src/test/resources` é apenas de teste local, com palavra-passe pública `changeit`.

## Ficheiros principais alterados/criados

### Android (Kotlin)
- `app/src/main/java/com/kairo/android/MainActivity.kt`
- `.../ai/KairoAI.kt`
- `.../api/KairoApiClient.kt`, `ApiModels.kt`, `ApiSettings.kt`
- `.../voice/VoiceController.kt`, `voice/stt/SpeechRecognizerManager.kt`, `voice/tts/TextToSpeechManager.kt`
- `.../control/ActionPolicy.kt`, `ActionDispatcher.kt`, `permissions/PermissionGuard.kt`
- `.../control/actions/AlarmLauncher.kt`, `ContactResolver.kt`, `MessagingLauncher.kt`, `DialerLauncher.kt`
- `.../accessibility/KairoAccessibilityService.kt`, `KairoNotificationService.kt`, `ScreenContextProvider.kt`, `ScreenModels.kt`
- `.../network/NetworkMonitor.kt`
- `.../ui/CoreOrbView.kt`

### Android (recursos e build)
- `AndroidManifest.xml` (INTERNET, ACCESS_NETWORK_STATE, READ_CONTACTS; serviços de acessibilidade e notificações)
- `res/layout/activity_main.xml`, `res/values/strings.xml`, `res/values/themes.xml`, `res/values/colors.xml`
- `res/drawable/bg_cosmic.xml`, `res/drawable/bg_input.xml`
- `res/xml/kairo_accessibility_service.xml`
- `app/build.gradle.kts` (dependências de teste JUnit e org.json)
- `.github/workflows/android-debug.yml` (corre `testDebugUnitTest` antes de `assembleDebug`)

### Cérebro Python e testes
- `app/src/main/python/kairo_brain/classifier.py`, `generator.py`, `pipeline.py`
- `prototype/brain/classifier.py`, `generator.py`, `pipeline.py`
- `prototype/tests/test_commands_v3.py`
- `app/src/test/java/com/kairo/android/control/ActionPolicyTest.kt`
- `app/src/test/java/com/kairo/android/api/ApiUrlPolicyTest.kt`
- `app/src/test/java/com/kairo/android/api/KairoApiClientHttpTest.kt`
- `app/src/test/java/com/kairo/android/accessibility/SensitiveTextFilterTest.kt`
- `app/src/test/resources/kairo_test.p12` (certificado só de teste)

## Testes feitos e resultados

| Verificação | Resultado |
|---|---|
| `python3 prototype/tests/test_classifier_v2.py` | Passou (testes existentes preservados) |
| `python3 prototype/tests/test_commands_v3.py` | Passou (13 comandos novos + regressões) |
| `python3 -m unittest discover -s server/tests -v` | 15 testes passaram |
| `./gradlew testDebugUnitTest` | 13 testes Kotlin passaram |
| `./gradlew assembleDebug` | APK debug gerado (≈25 MB) |

O teste `KairoApiClientHttpTest` usa um servidor HTTPS local falso com os endpoints `GET /health` e `POST /api/chat`; confirma:
1. Detecção do modo simples.
2. Cabeçalho `Authorization: Bearer`, `Content-Type: application/json` e `X-Request-Id`.
3. Corpo `messages` com histórico e vários turnos.
4. Resposta `{reply, model, done}`.
5. Erro 401 com mensagem do servidor.
6. Recusa de HTTP simples antes de qualquer ligação.

O certificado de teste é confiado apenas no teste; o código de produção mantém a validação normal do Android.

## Limitações e testes que faltam no telefone/VPS

- **VPS real não testada**: não há URL HTTPS nem token neste ambiente. O `/health` e `/api/chat` reais com `gemma3:4b` ainda precisam de confirmação no telefone.
- **Voz real não testada**: microfone, pausas, TTS `pt-MZ`/`pt-PT`, interrupção e repetição só foram compilados; precisam de teste no telefone.
- **Acessibilidade real não testada**: leitura de botões reais, notificações e navegação/voltar/início só foram compilados e revistos; precisam de teste com os serviços activados no telefone.
- **Contactos, SMS, discador e alarme**: não foram abertos num telefone real. Sem permissão de contactos, nomes não são resolvidos; usar número.
- **Ecrã bloqueado**: não testado. O Android pode limitar microfone e reconhecimento com o ecrã bloqueado; a app não mantém gravação escondida e termina a sessão em erros de permissão.
- **Protecção do token**: código usa Android Keystore/AES-GCM, mas o teste de execução no Keystore não corre no JVM. Verificar no telefone que o token sobrevive a reinício da app e que não aparece em texto simples nas preferências.
- **Interface**: não foi vista num telefone nem por captura de ecrã; só foi compilada.
- **Retry pendente**: fica em memória; se a app for fechada antes de a rede voltar, o pedido pendente perde-se. Só conversa é retentada; acções locais nunca são repetidas.
- **Idempotência na API Node**: o cliente envia `X-Request-Id`, mas se o servidor Node não usar esse cabeçalho, uma repetição após resposta perdida pode duplicar uma mensagem de conversa (não uma acção no telefone).
- **Servidor no repositório**: continua a ser a API Python da FASE 1 (`server/`), não a API Node da VPS. O cliente fala com ambas por detecção de `/health`.

## Como testar no telefone

1. Instalar o APK debug.
2. Tocar em **VPS**, indicar a URL pública `https://...` da API e o token Bearer. O estado deve ficar `VPS: ligada, IA disponivel`.
3. Tocar em **Iniciar sessão** e falar “Olá KAIRO”; confirmar resposta falada e que volta a ouvir.
4. Dizer “lê o ecrã” depois de activar o serviço em **Acessibilidade**.
5. Dizer “prepara uma mensagem para 912345678 a dizer olá”, confirmar com “sim” e ver o SMS pré-preenchido.
6. Desligar a Internet, pedir uma pergunta à IA, voltar a ligar e confirmar que o pedido é retomado uma vez.
