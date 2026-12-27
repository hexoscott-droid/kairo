# Melhorias de STT e classificacao v1.1

**Data:** apos testes de voz
**Estado:** implementado, aguarda teste

## Objetivo

Melhorar a taxa de acerto do reconhecimento de voz e a flexibilidade
do classificador para linguagem natural.

## Alteracoes no STT (SpeechRecognizerManager.kt)

- LANGUAGE_MODEL_WEB_SEARCH em vez de FREE_FORM
  (melhor para comandos em linguagem natural)
- EXTRA_MAX_RESULTS = 5 (pede varias hipoteses)
- Logging de resultados no logcat (para debug)
- Mantida logica de fallback on-device -> padrao em erro 12/13

## Alteracoes no classificador (classifier.py)

- Verbos de abertura expandidos: abre, abrir, abri, inicia, lanca,
  entra, abre la, abre-me, podes abrir, quero abrir, ...
- Verbos de fechar: fecha, fechar, podes fechar, quero fechar
- Verbos de ligar: liga, chama, telefona, faz uma chamada, liga para,
  podes ligar, quero ligar
- Verbos de pesquisa: pesquisa, procura, busca, o que e, o que sao
- Remocao de artigos (o, a, os, as, para o, para a)
- Reconhecimento de "bom dia", "como estas", "tudo bem", "hey", "ei"
- Reconhecimento de "nao esquecas" como MEMORIA_ESCRITA

## Limitacoes (v1.1)

- Sem stemming ou distancia de edicao: "whatsap" ainda nao e reconhecido
- Sem sinónimos de apps ("zap" -> WhatsApp) - proximo passo

## Backups

- docs/backups/SpeechRecognizerManager_v1.kt
- docs/backups/classifier_v1.py

## Alteracoes

- v1.1: STT otimizado + classificador flexivel.
