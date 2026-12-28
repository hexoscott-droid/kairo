# KAIRO 3.2 – Interpretação, contexto e execução real

## Estado da base de código (ponto de partida)

Antes desta alteração, o repositório **não tinha** `ToolCatalog` (31 ferramentas),
`ConversationStateMachine`, `ContextResolver`, `NotificationListenerService`,
pesquisa de notícias via VPS nem seleção de SIM. Estes componentes foram criados
de raiz, integrados na arquitetura existente (cérebro Python via Chaquopy + controlo Kotlin).
O catálogo tem **13 ferramentas** (não 31): só entram ferramentas com executor real.

## 1. Interpretação (cérebro Python)

Pipeline em três passos (`pipeline.py`):

1. **ContextResolver** (`dialog.resolve`): a mensagem responde ao estado atual?
   - Confirmação: `sim`, `ok`, `pode`… / `não`, `cancela`.
   - Escolha: `2`, `o segundo`, `SIM 1`, `o outro`, `as mais recentes`, `todas`.
   - Resposta a pergunta de slot: qualquer texto que não seja um pedido novo.
   - Leitura: `continua`, `repete`, `para`.
   - Notícias: `a segunda` (aprofundar um resultado).
2. **Classificador** (`classifier.py`): novos intents `NOTICIAS`, `LER_NOTIFICACOES`, `ENVIAR_MENSAGEM`.
   Um pedido novo interrompe uma pergunta pendente (ex.: “abre o WhatsApp” durante uma pergunta).
3. **Gerador** (`generator.py`): quando faltam dados, abre uma tarefa pendente.

## 2. Contexto persistente (ConversationStateMachine)

`dialog.py` guarda: intenção, parâmetros já fornecidos, slot em falta, pergunta pendente,
tipo de pergunta (slot / escolha / confirmação), fila de leitura, resultados de notícias e a última fala.
O estado é mantido entre pedidos no mesmo processo (`Context`).

Fluxos verificados:
- Notificações: `Leia as minhas notificações` → app? → `WhatsApp` → modo? → `As mais recentes` → leitura.
- Mensagem: número → canal (WhatsApp/SMS) → texto → **confirmação** → envio.
- Chamada: número → SIM (só se houver mais de um) → **confirmação** → chamada.
- Notícias: `Quais são as notícias de hoje?` → assunto? → `Programação` → pesquisa.

## 3. Notificações (NotificationListenerService)

- `notifications/KairoNotificationListener.kt` recebe notificações (ignora as do próprio KAIRO e as “em curso”).
- `notifications/NotificationStore.kt` guarda até 100 em memória.
- Acesso verificado com `NotificationManagerCompat.getEnabledListenerPackages`.
  Sem acesso, o KAIRO explica o caminho nas definições e **não** tenta contornar a permissão.
- O cérebro filtra por aplicação (alias + pacote), ignora notificações de sistema e sem texto,
  lê 3 de cada vez, e nunca inventa conteúdo.

## 4. Envio de mensagens

- `MessageSender.kt`: WhatsApp via `https://wa.me/<número>?text=…` (app WhatsApp preferida); SMS via `smsto:` com `sms_body`.
- Número moçambicano normalizado para `+258` (9 dígitos a começar por 8). Sem código de país, assume-se +258 e isso aparece na confirmação.
- **O envio final é feito pelo utilizador** na aplicação. Não há `SEND_SMS` nem acessibilidade.
  Por isso a resposta é “Preparei a mensagem…”, nunca “enviada”.

## 5. Chamadas e SIM

Permissões declaradas (só as usadas):
- `RECORD_AUDIO` – voz.
- `CALL_PHONE` – `ACTION_CALL` direto. Sem ela, abre o marcador com o número e diz isso.
- `READ_PHONE_STATE` – listar contas de chamada (SIM) via `TelecomManager.getCallCapablePhoneAccounts()`.

Não foi adicionada `READ_PHONE_NUMBERS` (causa do erro do teste): o KAIRO não lê números próprios.
A chamada usa `EXTRA_PHONE_ACCOUNT_HANDLE` com o SIM escolhido.
“Iniciei a chamada” só é dito se a Activity de chamada arrancar sem exceção;
a ligação efetiva não é verificável pela aplicação.

## 6. Notícias (VPS)

`news.py` faz `GET {base}/v1/news?q=<tema>&lang=pt` e espera `{"articles":[{title, source, published_at, summary, url}]}`.
- Endereço do VPS: propriedade Gradle `KAIRO_NEWS_BASE_URL` (ou variável de CI `vars.KAIRO_NEWS_BASE_URL`).
- Sem endereço, timeout, HTTP erro ou JSON inválido → mensagem explícita.
- Notícias sem data válida são descartadas. Notícias com mais de 48 h são apresentadas como antigas, com a data.

## 7. Catálogo de ferramentas (`tools.py`)

| Ferramenta | Parâmetros | Permissão | Executor | Confirmação | Estado |
|---|---|---|---|---|---|
| GET_TIME / GET_DATE / GET_BATTERY | – | – | android | não | funcional |
| OPEN_APP | target | – | android | não | funcional |
| CALL | phone, sim_index | CALL_PHONE | android | sim | funcional |
| SEND_MESSAGE | channel, phone, text | – | android | sim | funcional |
| READ_NOTIFICATIONS | – | acesso a notificações | python:notifications | não | funcional |
| NEWS_SEARCH | topic | internet | python:news | não | funcional |
| MEMORY_WRITE / READ / DELETE | – | – | python:memory | não | funcional |
| CLOSE_APP | target | – | – | – | pendente (sem executor) |
| WEB_SEARCH | query | – | – | – | pendente (sem executor) |

O teste `test_tools_audit.py` verifica que cada ferramenta funcional tem executor real
(módulo Python existente ou ramo no `ActionDispatcher`) e que as permissões usadas estão no manifesto.

## Testes automatizados

```
python3 -m unittest discover -s tests/python -p "test_*.py" -v
```

Executados no CI antes da compilação. Ver `tests/python/`:
- `test_resolver.py` – respostas curtas, escolhas, confirmações, leitura.
- `test_flows.py` – notícias (incl. falhas do VPS), notificações, mensagens, chamadas com SIM 1/2, contexto.
- `test_tools_audit.py` – catálogo, executores, permissões.

## Limitações conhecidas (dependem de configuração ou de testes físicos)

- O servidor VPS de notícias **não está configurado** neste repositório. Até lá, a pesquisa responde que não está disponível.
- Notificações são guardadas só em memória. Ao reiniciar o processo, é preciso aguardar novas notificações.
- Não há contactos: pedidos por nome (“liga à mãe”) pedem o número.
- “Ignora notificações irrelevantes quando solicitado” só cobre notificações de sistema e sem texto. Não há ainda um comando de filtro por voz.
- WhatsApp: a mensagem é preparada, não enviada. Não há automação de envio.
- Testes físicos no telefone (voz, SIM real, acesso a notificações, envio) **não foram executados** neste ambiente.
