# KAIRO — FASE 1: API privada + cliente Android

**Estado:** implementado e testado localmente com Ollama falso.
**Pendente:** publicar na VPS e testar com Ollama real e telefone real.

## Serviço Python (`server/`)

- `kairo_api/config.py`: configuração por variáveis de ambiente.
- `kairo_api/store.py`: registo de dispositivos; guarda só hash SHA-256 dos tokens; expiração e renovação.
- `kairo_api/ollama.py`: cliente Ollama (`/api/tags` e `/api/chat`) só com biblioteca padrão.
- `kairo_api/rate_limit.py`: limite de pedidos por dispositivo (20/min por omissão).
- `kairo_api/service.py`: regras e os 6 endpoints da FASE 1; validação de campos, cache de pedidos repetidos, prompts em português.
- `kairo_api/http.py`: servidor HTTP em `127.0.0.1`.
- `kairo_api/__main__.py`: arranque do serviço.
- `server/tests/test_api.py`: 15 testes de integração com Ollama falso.
- `server/README.md` e `server/.env.example`: documentação e configuração.

Endpoints: `GET /api/v1/health`, `POST /api/v1/auth/register`, `POST /api/v1/auth/validate`, `POST /api/v1/assistant/chat`, `POST /api/v1/assistant/intent`, `GET /api/v1/device/status`.

Segurança: HTTPS obrigatório (terminado num proxy inverso), chave de registo no servidor, token Bearer só mostrado uma vez, limites de tamanho, sem logs de conteúdo privado, lista fixa de intenções, `requires_confirmation` forçado em `SEND_MESSAGE`.

## Android

- `AndroidManifest.xml`: permissão `INTERNET`. A app não permite HTTP em claro.
- `api/KairoApiClient.kt`: cliente HTTPS com `HttpURLConnection`, timeout, repetição só em GET, `X-Request-Id` e recusa de URL sem `https://`.
- `api/SecureTokenStore.kt`: token cifrado com AES-GCM; chave em Android Keystore.
- `api/ApiSettings.kt`: URL da API configurável por `-PKAIRO_API_URL=https://...` ou na app.
- `api/ApiModels.kt` e `api/ApiResult.kt`: respostas e erros estruturados.
- `ai/KairoAI.kt`: emparelhamento, validação/renovação do token, saúde, chat com contexto local (até 10 mensagens) e intenção.
- `MainActivity.kt`: estado da VPS no ecrã e botão VPS para indicar URL e chave de registo.
- `app/build.gradle.kts`: campo `BuildConfig.KAIRO_API_URL`.

## Verificação feita

- `python3 -m unittest discover -s server/tests -v`: 15 testes passaram.
- Testes do classificador continuam a passar.
- Não foi possível compilar Kotlin/Android neste ambiente: não há Java nem Android SDK instalados.
- Não foi testado contra a VPS real nem contra Ollama real: não há acesso à VPS neste ambiente.

## Como testar quando houver acesso

1. Na VPS: seguir `server/README.md`, arrancar o serviço e configurar HTTPS.
2. `curl https://<dominio>/api/v1/health` deve devolver `status: ok` e `model_available: true`.
3. Na app: compilar com `./gradlew assembleDebug -PKAIRO_API_URL=https://<dominio>` ou usar o botão VPS.
4. Tocar em VPS, indicar a URL e a chave de registo. O estado deve passar a `VPS: ligada, IA disponivel`.

## Próximas fases

- FASE 2: testar instalação, permissões, voz, ligação, reconexão e falta de Internet no telefone.
- FASE 3: comandos básicos com verificação real (inclui volume, início, leitura do ecrã).
- FASE 4: WhatsApp, contactos, notificações e confirmação.
- FASE 5: Accessibility Service e leitura do ecrã.
- FASE 6: robustez e modo offline explícito na interface.
