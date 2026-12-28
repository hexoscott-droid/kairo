# KAIRO API privada

Serviço independente em Python (só biblioteca padrão) que fica entre a app Android e o Ollama.
O Ollama continua ligado apenas a `127.0.0.1:11434`.
O HTTPS fica num proxy inverso (por exemplo Caddy ou nginx) à frente desta API.

## Arranque local

```bash
cd server
export KAIRO_REGISTRATION_KEY="uma-chave-longa-e-aleatoria"
export KAIRO_API_DATA_DIR="./data"
export KAIRO_OLLAMA_URL="http://127.0.0.1:11434"
export KAIRO_OLLAMA_MODEL="gemma3:4b"
python3 -m kairo_api
```

Por omissão escuta em `127.0.0.1:8080`. Não exponha esta porta nem a 11434 à Internet.

Variáveis em [`.env.example`](.env.example). Segredos ficam no ambiente ou no systemd, nunca no repositório.

## Endpoints

Todas as respostas são JSON. Erros têm o formato:

```json
{"ok": false, "error": {"code": "CODIGO", "message": "Mensagem curta."}}
```

Os endpoints protegidos usam `Authorization: Bearer <token>`.
Os pedidos de chat e intent aceitam `X-Request-Id`. O mesmo pedido repetido com o mesmo id devolve a resposta guardada em cache e não chama o Ollama outra vez.

### GET /api/v1/health

Público. Verifica a API e o Ollama.

```json
{
  "ok": true,
  "status": "ok",
  "service": "kairo-api",
  "version": "1.0.0",
  "ollama": {"reachable": true, "model": "gemma3:4b", "model_available": true}
}
```

`status` é `ok` ou `degraded`. Se o Ollama estiver em baixo, a API responde 200 com `degraded`.

### POST /api/v1/auth/register

Público, mas exige a `KAIRO_REGISTRATION_KEY` do servidor.

Pedido:

```json
{"device_id": "device-001", "device_name": "Telefone", "registration_key": "<chave>"}
```

Resposta 201 (ou 200 se o dispositivo já existia e o token foi renovado):

```json
{
  "ok": true,
  "device_id": "device-001",
  "device_name": "Telefone",
  "token": "<token>",
  "token_type": "Bearer",
  "expires_at": 1798761600,
  "expires_in": 2592000
}
```

O servidor guarda só o hash SHA-256 do token. O token só é mostrado nesta resposta.

### POST /api/v1/auth/validate

Protegido. Corpo opcional `{"renew": false}`.
`renew: true` devolve um token novo e invalida o anterior.

```json
{
  "ok": true,
  "valid": true,
  "renewed": true,
  "token_type": "Bearer",
  "token": "<token novo, só quando renewed=true>",
  "device": {"device_id": "device-001", "device_name": "Telefone", "created_at": 0, "last_seen": 0, "expires_at": 0},
  "expires_in": 2592000
}
```

### POST /api/v1/assistant/chat

Protegido. Limite por omissão: 20 pedidos por minuto por dispositivo.

Pedido:

```json
{
  "message": "Explica como activar o leitor de ecra.",
  "conversation_id": "opcional",
  "history": [
    {"role": "user", "content": "Ola"},
    {"role": "assistant", "content": "Ola, Senhor."}
  ]
}
```

`history` é opcional, máximo 10 mensagens, só `user` e `assistant`.

Resposta:

```json
{"ok": true, "reply": "Resposta em portugues.", "model": "gemma3:4b", "conversation_id": "..."}
```

Códigos de erro: `UNAUTHORIZED`, `RATE_LIMITED`, `INVALID_MESSAGE`, `MESSAGE_TOO_LONG`, `INVALID_HISTORY`, `AI_UNAVAILABLE`.

### POST /api/v1/assistant/intent

Protegido. Pede ao modelo uma intenção estruturada e valida-a contra uma lista fixa.

Pedido: `{"text": "abre o whatsapp"}`

Resposta:

```json
{
  "ok": true,
  "intent": {
    "intent": "OPEN_APP",
    "application": "WhatsApp",
    "target": "",
    "recipient": "",
    "message": "",
    "query": "",
    "requires_confirmation": false,
    "confidence": 0.95
  },
  "model": "gemma3:4b"
}
```

Intenções permitidas: `OPEN_APP`, `CLOSE_APP`, `CALL`, `SEND_MESSAGE`, `READ_NOTIFICATIONS`, `SET_VOLUME`, `SET_BRIGHTNESS`, `OPEN_SETTINGS`, `SEARCH`, `GET_TIME`, `GET_DATE`, `GET_BATTERY`, `MEMORY_REMEMBER`, `MEMORY_FORGET`, `CHAT`, `UNKNOWN`.
Campos desconhecidos são removidos. `SEND_MESSAGE` força `requires_confirmation=true`.
Aceita `X-Request-Id` (devolvido como `request_id`). Pode incluir `tool_call` validado contra a lista fixa de ferramentas (ver abaixo).

### POST /api/v1/assistant/tool

Protegido. A IA escolhe uma ferramenta do catálogo fixo; nunca recebe código nem comandos de shell.

Pedido: `{"text": "abre o whatsapp"}`

Resposta: `{"ok": true, "tool_call": {"name": "OPEN_APP", "arguments": {"app": "WhatsApp"}, "requires_confirmation": false}, "model": "gemma3:4b", "request_id": "..."}`

Ferramentas permitidas: `ALARM_REMAINING`, `CALL`, `CANCEL_ALARM`, `CANCEL_TASK`, `CANCEL_TIMER`, `GET_BATTERY`, `GET_CONNECTIVITY`, `GET_DATE`, `GET_SIM_INFO`, `GET_TIME`, `GET_VOLUME`, `GO_BACK`, `GO_HOME`, `LIST_ALARMS`, `LIST_CALENDAR_EVENTS`, `LIST_TASKS`, `LIST_TIMERS`, `MEDIA_NEXT`, `MEDIA_PAUSE`, `MEDIA_PLAY`, `MEDIA_PREVIOUS`, `OPEN_APP`, `OPEN_SETTINGS`, `PREPARE_MESSAGE`, `READ_NOTIFICATIONS`, `READ_SCREEN`, `RESOLVE_CONTACT`, `SET_ALARM`, `SET_TIMER`, `SET_VOLUME`, `WEB_SEARCH`.
Nome desconhecido, argumentos inválidos ou texto com tentativa de injecção devolvem `tool_call: null`. O telefone volta a validar localmente antes de executar.

### POST /api/v1/assistant/chat/stream

Protegido. Resposta `text/event-stream` com os eventos `meta`, `delta`, `done` ou `error`.

```
event: meta
data: {"model":"gemma3:4b","conversation_id":"...","request_id":"..."}

event: delta
data: {"text":"Ola "}

event: done
data: {"ok":true,"reply":"Ola Senhor.","model":"gemma3:4b","conversation_id":"...","request_id":"...","done":true}
```

O cancelamento do lado do cliente fecha a ligação e o servidor pára o gerador Ollama. O mesmo `X-Request-Id` durante 5 minutos devolve a resposta em cache sem voltar a chamar o modelo. Se o servidor for antigo (404/405), a app usa `/assistant/chat` automaticamente.

### GET /api/v1/device/status

Protegido. Devolve dados do dispositivo e limites. Nunca devolve tokens nem hashes.

```json
{
  "ok": true,
  "device": {"device_id": "device-001", "device_name": "Telefone", "created_at": 0, "last_seen": 0, "expires_at": 0},
  "limits": {"ai_requests_per_minute": 20, "max_message_chars": 2000}
}
```

### Emparelhamento seguro entre dispositivos

Cada dispositivo tem de autorizar o emparelhamento. O dispositivo que inicia recebe um código de 6 dígitos, válido 10 minutos e de uso único; o outro telefone introduz o código para aprovar. O servidor guarda só o hash do código e nunca devolve tokens de outro dispositivo. Qualquer um dos dois lados pode revogar.

- `POST /api/v1/pairing/request` (protegido). Corpo `{}` ou `{"target_device_id": "device-002"}`. Resposta 201 com `pairing_id`, `code` e `expires_at`.
- `POST /api/v1/pairing/approve` (protegido). Corpo `{"code": "123456"}`. O próprio dispositivo que pediu não pode aprovar. Cinco códigos errados bloqueiam tentativas durante 10 minutos.
- `GET /api/v1/pairing` (protegido). Lista os emparelhamentos em que o dispositivo é parte, com `peer_device_id`, `peer_device_name`, `online` e `status` (`pending`, `active`, `expired`, `revoked`). `online` usa uma janela de 120 segundos desde o último pedido autenticado.
- `POST /api/v1/pairing/revoke` (protegido). Corpo `{"pairing_id": "..."}`. Só o requerente ou o aprovador podem revogar.

### Tarefas remotas entre telefones emparelhados

Só funcionam entre dispositivos com emparelhamento `active`. Só ferramentas de informação são aceites: `GET_TIME`, `GET_DATE`, `GET_BATTERY`, `GET_CONNECTIVITY`, `LIST_ALARMS`, `LIST_TIMERS`, `GET_VOLUME`, `READ_NOTIFICATIONS`. O telefone que recebe volta a aplicar a sua própria lista local de ferramentas autorizadas (desligada por omissão no painel).

- `POST /api/v1/remote/send` (protegido). Corpo `{"target_device_id": "device-b", "tool": "GET_BATTERY", "arguments": {}, "task_id": "task-...", "ttl_seconds": 300}`. `ttl_seconds` entre 30 e 3600. Resposta 201 com `task_id`, `status`, `target_online`, `expires_at`, `duplicate`. Repetir o mesmo `task_id` com o mesmo remetente, destino e ferramenta devolve 200 com `duplicate: true` e não cria outra tarefa; outro uso do mesmo `task_id` devolve 409 `TASK_CONFLICT`. Sem emparelhamento activo: 403 `NOT_PAIRED`; ferramenta fora da lista: 422 `TOOL_NOT_ALLOWED`; argumentos inválidos: 422 `INVALID_TOOL_CALL`.
- `POST /api/v1/remote/poll` (protegido, corpo `{}`). Devolve até 10 tarefas `queued`/`delivered` não expiradas para o dispositivo; a primeira entrega muda o estado para `delivered`; tarefas expiradas passam a `expired` e não são devolvidas.
- `POST /api/v1/remote/result` (protegido). Corpo `{"task_id": "...", "status": "completed"|"failed", "message": "..."}`. Só o dispositivo de destino pode responder. Um segundo resultado devolve 409 `DUPLICATE_RESULT`; emparelhamento revogado devolve 403 `PAIRING_REVOKED`.
- `GET /api/v1/remote/history` (protegido). Histórico (até 50) só para os dois dispositivos envolvidos, com `direction` (`sent`/`received`), ferramenta, estado, resultado, nomes e `sender_online`/`target_online`.

Isto permite enviar tarefas e receber resultados. O modelo remoto não pode pedir chamadas, mensagens, alarmes nem alterações de definições.

## Segurança

- O registo fica desactivado se `KAIRO_REGISTRATION_KEY` não estiver definida.
- Tokens aleatórios de 32 bytes, guardados só como hash; expiram em 30 dias por omissão.
- Limite de tamanho do corpo (64 KB por omissão) e limite de pedidos por dispositivo.
- Logs registam método, rota, estado e duração. Não registam tokens, mensagens nem chaves.
- A API só aceita JSON e valida todos os campos antes de chamar o Ollama.
- O modelo nunca executa código nem acções no telefone: só escolhe ferramentas de uma lista fixa; o telefone valida outra vez antes de executar.
- Histórico e texto com tentativa de prompt injection são filtrados antes de chegar ao modelo; respostas do modelo com injection são descartadas.
- Tarefas remotas exigem emparelhamento activo, usam `task_id` idempotente e aceitam um único resultado.

## Testes

```bash
python3 -m unittest discover -s server/tests -v
```

Os testes usam um Ollama falso local. Não precisam de Internet nem da VPS.

## Publicação na VPS (exemplo)

1. Copiar a pasta `server/` para a VPS (por exemplo `/opt/kairo-api`).
2. Criar o utilizador de serviço e a pasta de dados `/var/lib/kairo-api`.
3. Criar `/etc/kairo-api.env` com as variáveis (permissões `600`).
4. Criar a unidade systemd:

```ini
[Unit]
Description=KAIRO API
After=network.target ollama.service

[Service]
User=kairo
WorkingDirectory=/opt/kairo-api
EnvironmentFile=/etc/kairo-api.env
ExecStart=/usr/bin/python3 -m kairo_api
Restart=on-failure
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ReadWritePaths=/var/lib/kairo-api

[Install]
WantedBy=multi-user.target
```

5. Pôr o Caddy ou nginx a terminar HTTPS para `127.0.0.1:8080`, por exemplo com Caddy:

```
api.exemplo.mz {
    reverse_proxy 127.0.0.1:8080
}
```

6. Confirmar: `curl https://api.exemplo.mz/api/v1/health`
7. Confirmar que a porta 11434 e a porta 8080 não estão abertas para a Internet.

O domínio e o certificado reais devem ser definidos na VPS. Não estão inventados neste repositório.
