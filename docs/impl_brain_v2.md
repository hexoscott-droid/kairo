# KAIRO v2 — Classifier + Context + Memory + Control

**Data:** apos v1.3 da memoria
**Estado:** implementado, aguarda build e teste

## O que mudou

### Classifier v2
- Verbos expandidos (abre, abrir, abri, inicia, lanca, entra, vai ao, etc.)
- Fuzzy verb matching (Levenshtein <= 1) para erros de STT
- Context references ("abre-o", "abre isso")
- Novos intents: GET_TIME, GET_DATE, GET_BATTERY
- Novo intent: MEMORIA_ESQUECE
- Novos intents: CONFIRMACAO_SIM, CONFIRMACAO_NAO

### Context v2
- last_target (para referencias)
- pending_intention (para confirmacao futura)
- topic (placeholder)

### Memory v2
- delete_facts(keyword)
- list_all()
- clear()
- validacao (fact vazio rejeitado, max 500 chars, dedup)

### Control v2 (Kotlin)
- TimeAction — "Sao HH:mm, Senhor."
- DateAction — "Hoje e <data>, Senhor."
- BatteryAction — "A bateria esta a X%, Senhor."
- AppRegistry com aliases:
  - zap -> whatsapp
  - insta -> instagram
  - face -> facebook
  - tubas -> youtube
  - crom -> chrome
  - etc.
- ActionDispatcher com acoes GET_TIME, GET_DATE, GET_BATTERY

### Voice
- TTS interrompido quando o utilizador toca no microfone

### MainActivity
- Query actions (GET_*) — fala o resultado do dispatcher
- External actions — fala o ack do cerebro

## Frases novas que funcionam

| Frase | Comportamento |
|-------|---------------|
| abre o zap | abre WhatsApp |
| abre o insta | abre Instagram |
| abre o face | abre Facebook |
| abre tubas | abre YouTube |
| que horas sao | "Sao HH:mm, Senhor." |
| que dia e hoje | "Hoje e <data>, Senhor." |
| qual a bateria | "A bateria esta a X%, Senhor." |
| abre o WhatsApp + fecha-o | referencia funcional |
| esquece o cafe | apaga factos com "cafe" |
| apaga tudo | limpa memoria |

## Fora de escopo desta v2

- IA hibrida (online LLM) — adiado
- Wake word — adiado (precisa Vosk/Porcupine)
- Design visual — adiado
- Port para Kotlin — adiado

## Backups
- docs/backups/v2/*

## Alteracoes
- v2.0: classifier + context + memory + control + voice tweaks.
