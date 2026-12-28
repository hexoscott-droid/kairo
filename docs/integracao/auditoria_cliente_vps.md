# Auditoria: cliente Android ↔ VPS (integração real)

Data: 2026-12-28 · Ramo: `arena/d922e12f-kairo`

## Estado verificado no repositório

| Item | Estado |
|---|---|
| Cliente HTTP para `/api/chat` | **Inexistente.** Não há Ktor, OkHttp nem chamada ao Gemma. O cérebro é só regras locais. |
| `KAIRO_NEWS_BASE_URL` | Vazio em `gradle.properties`. Só entra no `DeviceSnapshot` como `news_base_url`. |
| Módulo de notícias (`kairo_brain/news.py`) | Chama `GET {base}/v1/news?q=<tema>&lang=pt` com `urllib`, **sem cabeçalho de autenticação**. |
| Token | Não existe mecanismo. Não deve ir para código, Gradle nem APK. |
| Timeouts / erros | Notícias: 8 s, erros traduzidos para português. Chat: não existe. |
| Histórico / sessão | Contexto local em memória (`context.py`) e memória cifrada para notas. Não é enviado a nenhum servidor. |

## Estado verificado na VPS (a partir do sandbox, só leitura)

| Pedido | Resultado |
|---|---|
| `GET https://3080-agrlrgekn5w5egxrbtjgpldyo4.instabox.tech/health` | Responde: `{"status":"ok","service":"kairo-api","model":"gemma3:4b"}` |
| `GET …/v1/news?q=teste&lang=pt` | Erro ao ler (código não visível). **Rota não confirmada.** |
| `POST /api/chat` | **Não testado.** O contrato (campos, cabeçalho do token) não é conhecido. |

## Bloqueios antes de implementar

1. **Código da API (`/opt/kairo-api/index.js`)** — sem ele não se sabe o formato exato de `/api/chat`, o nome do cabeçalho do token, nem se existe `/v1/news`. Enviar sem segredos (ver `grep` abaixo).
2. **Forma de guardar o token no telemóvel** — proposta: Android Keystore (AES-GCM, mesmo mecanismo da memória cifrada), introduzido pelo utilizador num ecrã próprio; nunca no código.

## Comandos de leitura pedidos (sem segredos)

```bash
cd /opt/kairo-api
grep -nE 'app\.(get|post|use|listen)|Authorization|Bearer|req\.headers|trust proxy|HOST|PORT' index.js
```

## Resultado do grep em `/opt/kairo-api/index.js` (2026-12-28)

- Rotas existentes: **`GET /health`** e **`POST /api/chat`** (com `authenticate` e `chatLimiter`). **Não existe `/v1/news`.** A pesquisa de notícias não tem rota no servidor atual.
- Autenticação: `Authorization: Bearer <token>`, validada pelo middleware `authenticate` (linha ~39).
- Segurança: `helmet`, `express.json` com limite de 32 kb.
- Bind: `HOST` por omissão é `127.0.0.1` (linha 15). A auditoria anterior apontava `0.0.0.0:3080`; confirmar a variável `HOST` no serviço `kairo-api` (sem mostrar valores de segredos).
- Falta ver: corpo de `/api/chat` (linhas 16–155): campos aceites, formato da resposta, streaming, limites.

## Contrato real de `POST /api/chat` (lido em `/opt/kairo-api/index.js`)

- Cabeçalho: `Authorization: Bearer <API_TOKEN>`. Sem token ou token errado → 401.
- Corpo: `{"messages":[{"role":"user"|"assistant","content":"…"}]}`, 1 a 12 mensagens, a última tem de ser `user`, `content` até 6000 caracteres.
- Resposta 200: `{"reply":"…","model":"gemma3:4b","done":true}`. Sem streaming.
- Erros: 400 (formato), 401 (token), 429 (20 pedidos por 5 min), 502 (motor), 504 (120 s).
- Sistema: prompt de acessibilidade em pt-MZ, `temperature 0.3`, `num_predict 350`.
- Risco: o `rateLimit` não tem `trust proxy`. Atrás do túnel e do Caddy, todos os clientes podem partilhar um IP e o limite de 20/5 min passa a ser comum.
- Não existe `/v1/news`. A pesquisa de notícias precisa de rota nova ou de outra fonte.

## Estado da implementação

- `app/src/main/python/kairo_brain/vps_chat.py`: cliente Python (urllib). Recebe URL e token como argumentos; não os guarda nem os imprime. Erros traduzidos para português. Exige HTTPS fora de 127.0.0.1/localhost.
- `tests/python/test_vps_chat.py`: 16 testes contra um servidor local que imita o contrato (sucesso, contexto, limites de tamanho, 401, 429, 502, HTML inválido, resposta vazia, timeout, falha de rede, token nunca em erros). Total Python: 59 testes OK.
- **Ainda não ligado** ao pipeline nem ao Android. Falta decidir que pedidos vão para a VPS, o armazenamento seguro do token no telemóvel e a integração no `MainActivity`. Não há teste no telemóvel ainda.

## Verificação real (2026-12-28, a partir do PC do utilizador)

- `POST https://3080-agrlrgekn5w5egxrbtjgpldyo4.instabox.tech/api/chat` com Bearer → **HTTP/2 200**, resposta do `gemma3:4b` em português. `ratelimit` ativo (20 / 300 s).
- `https://kairoassistente.duckdns.org` → **não resolve** (DNS). Por resolver antes de usar como endereço fixo da app.
- Nota de qualidade: a resposta usa "você"; o prompt de sistema pede pt-MZ. Ajustar o prompt é decisão para a fase de testes de conversa.

## Ligação ao Android (commit 7188462)

- **Roteamento:** só `AMBIGUA` (não reconhecido localmente) e `PESQUISA` (pergunta geral) vão à VPS, e só com servidor configurado. Comandos locais e `CONVERSA` ficam no telemóvel. Respostas de `PESQUISA` terminam com "Esta resposta vem do modelo, sem pesquisa na internet".
- **Contexto enviado:** só as últimas 8 trocas da conversa e a mensagem atual. Não são enviadas memórias guardadas nem dados do dispositivo.
- **Definições (ecrã "Servidor KAIRO"):** endereço (HTTPS obrigatório) e token. O token é guardado cifrado (AES-256-GCM, Android Keystore) e nunca volta a ser mostrado.
- **Verificação:** "Verificar ligação" faz `GET /health`. O estado no ecrã principal só mostra "ligado" depois de uma verificação bem-sucedida. O token só é validado na primeira conversa.
- **Permissões novas:** apenas `INTERNET`.
- **Testes:** 65 testes Python OK (incluindo roteamento e erros). CI do commit 7188462: sucesso (compilação do APK, testes, assinatura).
- **Por verificar no telemóvel:** toda a parte Android (ecrã, Keystore, `/health`, conversa real). A suite ADB T19 foi atualizada, porque com servidor configurado a entrada incompreensível passa a ser respondida pelo Gemma.

## Primeiro teste real no telemóvel (SM-A145F, 2026-12-28)

Resultado: 6/6 casos tecnicamente OK. Contexto funciona (o nome "Shelton" foi recordado).

Problemas de qualidade encontrados:
- **Hora inventada:** o modelo respondeu "Atualmente são 15:47" (a hora real era 23:21). O modelo não tem relógio. Correção: o cliente envia data e hora atuais de Maputo (UTC+2) em cada pedido.
- **Respostas longas:** vários parágrafos com sugestões. Correção: o cliente limita a resposta a duas frases e 400 caracteres. Não é possível alterar o prompt do servidor sem autorização.
- **Limitação:** quando a primeira frase é só uma saudação ("Olá! Claro."), o corte deixa pouca informação.
- **Pendente:** o servidor ainda usa `num_predict 350` e não tem `trust proxy`.

## Decisão (2026-12-28)

- O modelo Gemma 3 4B não trata de horas. A hora certa do KAIRO vem sempre do telemóvel ("que horas são" é local). Frases da VPS com uma hora são removidas antes de serem lidas (`shorten_for_speech`). Não se insiste em corrigir o modelo nesse ponto.
- Restantes limitações do modelo (factos atuais, notícias) não se resolvem com o modelo: dependem de pesquisa externa, ainda por fazer.
