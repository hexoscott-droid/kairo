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
- `GET /api/v1/pairing` (protegido). Lista os emparelhamentos em que o dispositivo é parte, com `peer_device_id`, `peer_device_name` e `status` (`pending`, `active`, `expired`, `revoked`).
- `POST /api/v1/pairing/revoke` (protegido). Corpo `{"pairing_id": "..."}`. Só o requerente ou o aprovador podem revogar.

Isto prepara a relação segura entre telefones. Ainda não existe execução remota de acções: qualquer controlo futuro terá de exigir autorização explícita e revogável em cada pedido.

## Segurança

- O registo fica desactivado se `KAIRO_REGISTRATION_KEY` não estiver definida.
- Tokens aleatórios de 32 bytes, guardados só como hash; expiram em 30 dias por omissão.
- Limite de tamanho do corpo (64 KB por omissão) e limite de pedidos por dispositivo.
- Logs registam método, rota, estado e duração. Não registam tokens, mensagens nem chaves.
- A API só aceita JSON e valida todos os campos antes de chamar o Ollama.
- O modelo nunca executa código nem acções no telefone.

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
