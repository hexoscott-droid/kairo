# KAIRO — FASE 0: Auditoria

Data: 2026-12-28 · Ramo: `arena/d922e12f-kairo` · Base: `eb4db27`

Esta auditoria mede o estado real do código. Cada linha foi verificada no repositório
(ficheiros, testes, pesquisa de APIs). "Teste físico" = executado num telefone real:
**nenhuma funcionalidade foi testada fisicamente nesta auditoria.**

## 1. Inventário

| Área | Ficheiros | Linhas |
|---|---|---|
| Kotlin (`app/src/main/java`) | 25 | ~914 |
| Python — cérebro (`app/src/main/python/kairo_brain`) | 13 | ~1661 |
| Testes Python (`tests/python`) | 4 | 38 testes, todos a passar (local e CI) |
| Testes Android (`app/src/test`, `app/src/androidTest`) | **0** | — |
| Servidor (`server/`) | **inexistente** | — |
| CI | `.github/workflows/build-apk.yml` | testes Python + APK + resumo de assinatura |

## 2. Matriz de capacidades

Estados: **Implementado** (código + teste automatizado), **Parcial** (código sem teste completo
ou sem cobertura de todos os casos), **Não implementado**.

| # | Funcionalidade (spec) | Estado | Teste automatizado | Teste físico | Permissão Android | Dependência | Limitações |
|---|---|---|---|---|---|---|---|
| 1 | Hora, data, bateria | Implementado | Classificador: sim | Não | — | Local | Sem teste de dispositivo |
| 2 | Abrir aplicações | Implementado | Classificador: sim; resolução de alias no Kotlin: **não** | Não | — | Local | Alias fixos; resolução por rótulo pode falhar |
| 3 | Fechar aplicações | **Não implementado** (recusa explícita) | — | — | — | — | Android não permite sem acessibilidade |
| 4 | Conversação geral (saudações) | Parcial | Sim (resposta fixa) | Não | — | Local | Sem IA: respostas fixas, sem raciocínio |
| 5 | Contexto de várias mensagens | Implementado | Sim (18 cenários) | Não | — | Local | Contexto só em memória (perde-se ao reiniciar) |
| 6 | Respostas curtas (sim/não/2/…) | Implementado | Sim | Não | — | Local | — |
| 7 | Leitura de notificações | Implementado | Sim (lógica) | **Não** | Acesso a notificações (manual) | Local | Notificações só em memória; sem resumo |
| 8 | Envio de mensagens (WhatsApp/SMS) | Parcial | Sim (texto e confirmação) | **Não** | — | App WhatsApp instalada | Só prepara; envio é manual; sem contactos (só número) |
| 9 | Chamadas e seleção de SIM | Parcial | Sim (lógica) | **Não** | CALL_PHONE, READ_PHONE_STATE | Telecom | Nunca verificado se a chamada foi efetuada; sem contactos |
| 10 | Notícias (VPS) | Parcial | Sim (com servidor HTTP local) | **Não** | Internet | Servidor VPS | **Servidor não existe nem está configurado** |
| 11 | Alarmes | **Não implementado** | — | — | — | — | — |
| 12 | Temporizadores e lembretes | **Não implementado** | — | — | — | — | — |
| 13 | Voz: botão de ativação | Parcial | **Não** | **Não** | RECORD_AUDIO | Google STT | Só *push-to-talk* (não contínuo) |
| 14 | Voz: conversação contínua | **Não implementado** | — | — | — | — | — |
| 15 | Voz: palavra de ativação | **Não implementado** | — | — | — | — | — |
| 16 | Voz: interrupção imediata | Parcial | **Não** | **Não** | — | — | Botão do microfone para a fala; "para" interrompe só a leitura de notificações |
| 17 | Voz: comandos "fala mais devagar/rápido", "explica melhor", "volta atrás" | **Não implementado** | — | — | — | — | — |
| 18 | Voz: seleção de voz e velocidade | **Não implementado** | — | — | — | — | Apenas pt-PT por omissão |
| 19 | Cérebro híbrido (local/VPS/externo) | **Não implementado** | — | — | — | — | Só nível local existe |
| 20 | Motor de intenções (25 intenções da spec) | Parcial | Sim | Não | — | — | Cobre ~12 de 25; sem CHANGE_SETTING, MEDIA, CALENDÁRIO, ROTINAS, etc. |
| 21 | Catálogo de ferramentas | Parcial | Sim (auditoria) | — | — | — | 13 entradas; 11 funcionais, 2 pendentes |
| 22 | Planeador de tarefas | **Não implementado** | — | — | — | — | Só tarefas de 1 intenção com slots |
| 23 | Memória de preferências/conversas/tarefas/rotinas | Parcial | Sim (factos) | Não | — | — | **Só factos, em JSON sem cifra** |
| 24 | Encriptação de memória | **Não implementado** | — | — | — | — | Texto simples em `filesDir` |
| 25 | Acessibilidade (ler ecrã, clicar) | **Não implementado** | — | — | BIND_ACCESSIBILITY_SERVICE | — | — |
| 26 | Calendário | **Não implementado** | — | — | READ/WRITE_CALENDAR | — | — |
| 27 | Multimédia (controlo de sessões) | **Não implementado** | — | — | — | — | — |
| 28 | Rotinas e automação | **Não implementado** | — | — | — | — | — |
| 29 | Proatividade | **Não implementado** | — | — | — | — | — |
| 30 | Segurança central (SecurityManager) | **Não implementado** | — | — | — | — | Confirmações existem só para CALL/SEND |
| 31 | Servidor VPS (gateway, auth, IA, etc.) | **Não implementado no repositório** | — | — | — | VPS externa | Sem `server/`; sem acesso à VPS a partir do sandbox |
| 32 | Streaming de respostas | **Não implementado** | — | — | — | — | — |
| 33 | Emparelhamento de dispositivos | **Não implementado** | — | — | — | — | — |
| 34 | Painel de controlo | **Não implementado** | — | — | — | — | Só `MainActivity` com texto |
| 35 | Interface futurista | Parcial | — | Não | — | — | Layout básico; ícone novo (ver `docs/impl_icon_kairo.md`) |
| 36 | Acessibilidade para cegos (TalkBack) | **Não verificado** | — | — | — | — | Sem `contentDescription` auditado |
| 37 | Modo offline (comandos locais) | Parcial | Sim | Não | — | — | Funciona por construção; não há sincronização |
| 38 | Testes Android (unitários/instrumentados) | **Não implementado** | — | — | — | — | Zero testes Kotlin |

## 3. Falhas e riscos encontrados na auditoria

| Gravidade | Problema | Evidência |
|---|---|---|
| **Alta** | Chave de assinatura **no repositório público** | `app/keystore/kairo-release.p12`; repositório `isPrivate=false` |
| **Alta** | Memória do utilizador em **texto simples** | `memory.py` grava JSON sem cifra |
| **Alta** | Nenhuma funcionalidade verificada fisicamente | Secção 2, colunas "Teste físico" |
| Média | Resolução de apps por rótulo pode abrir app errada | `AppRegistry.searchByLabel` |
| Média | Contexto só em memória: perde-se ao reiniciar | `Context` sem persistência |
| Média | Sem testes Kotlin: regressões no Android não são detetadas | `app/src/test` inexistente |
| Média | Chamada "iniciada" sem confirmar o resultado real | `CallAction`: só indica que a Activity arrancou |
| Baixa | `TextToSpeechManager` só pt-PT, sem seleção de voz | — |
| Baixa | `build.gradle.kts.bak` obsoleto no repositório | `app/` |
| Baixa | `CLOSE_APP` aparece como `pendente` no catálogo mas o classificador ainda o reconhece | `classifier.py` |

## 4. Dependências externas

- **VPS Debian 13** com Ollama e Gemma 3 4B, API na porta 3080, `/health` e `/api/chat`:
  **não auditada**. O sandbox só alcança `github.com`, `pypi.org`, `registry.npmjs.org`, etc.
  Para auditar é necessário acesso (ou comandos executados pelo utilizador na VPS).
- **Google Speech Recognition / TTS** no dispositivo: dependente do serviço Google.
- **WhatsApp**: apenas via `wa.me` e intents; sem API privada (correto segundo a spec).

## 5. Critérios de aceitação por fase

Cada fase só avança quando todos os critérios estiverem cumpridos, com evidência (teste automatizado
e, para Android, teste físico registado).

| Fase | Critérios de aceitação |
|---|---|
| 1 — Fundação | Base de dados cifrada; segredos fora do repositório; testes Kotlin no CI; estado do sistema visível na UI |
| 2 — Voz | Conversação contínua sem tocar no botão; interrupção < 300 ms (medido); palavra de ativação só se suportada; testes físicos de 10 comandos de voz |
| 3 — Cérebro | Intenções da spec com validação, permissão, executor e resultado estruturado; contexto persistente após reinício |
| 4 — Android | Alarmes criados e verificados no sistema; chamada: resultado real registado; mensagens: confirmação obrigatória; acessibilidade com teste físico |
| 5 — VPS | Auditoria do servidor documentada; `/health` e `/api/chat` testados; streaming; timeout e retry; sem porta interna exposta |
| 6 — Organização | Calendário lido e escrito com permissão; rotinas com histórico |
| 7 — Multimédia | Controlo de uma sessão real; nunca simular reprodução |
| 8 — Acessibilidade avançada | TalkBack testado no telefone; câmara só com consentimento e indicação visível |
| 9 — Multi-dispositivo | Emparelhamento com código; revogação testada; sem controlo secreto |
| 10 — Avançado | Monitorização com métricas reais; recuperação após falha testada |

## 6. Decisões necessárias antes da FASE 1

1. **Visibilidade do repositório:** tornar privado (recomendado, dado o risco da chave e da memória).
2. **VPS:** dar acesso de leitura (ou executar eu os comandos de auditoria que indicar) para auditar Node/Python/Ollama.
3. **Teste físico:** quem testa cada fase no telefone e com que SIM/contactos.
4. **Ordem:** confirmar que se segue a FASE 1 (fundação: cifra de memória e testes Kotlin) antes da voz.
