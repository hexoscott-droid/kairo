
# Sistema de Voz v1.0 — push-to-talk + TTS

**Data:** primeira implementacao de voz
**Estado:** implementado, aguarda teste no telefone

## Decisoes aplicadas

- V1: STT = SpeechRecognizer do Android (nativo, offline quando modelo instalado)
- V2: TTS = TextToSpeech do Android (nativo, offline quando voz instalada)
- V3: ativacao = botao push-to-talk (wake word em v1.1)
- V4: fluxo = botao -> STT -> cerebro Python -> TTS

## Ficheiros criados

### Kotlin (voice/)
- voice/stt/SpeechRecognizerManager.kt
- voice/tts/TextToSpeechManager.kt
- voice/VoiceController.kt

### Kotlin (atualizado)
- MainActivity.kt (integracao voz + permissao)

### Recursos (atualizados)
- AndroidManifest.xml (+RECORD_AUDIO +queries STT/TTS)
- res/layout/activity_main.xml (+statusText +micButton)
- res/values/strings.xml (+mic)

### Backups
- docs/backups/MainActivity_v1_textOnly.kt

## Fluxo push-to-talk

1. Utilizador toca em "Microfone"
2. Se nao tiver permissao: pede RECORD_AUDIO
3. Se tiver: STT comeca a ouvir (mostra "A ouvir..." e parciais)
4. STT devolve texto -> input atualizado
5. Texto vai ao cerebro Python via handle_for_android
6. Resposta mostrada em outputText
7. TTS le a resposta em voz alta
8. Estado volta a "Pronto"

## Estados visiveis (statusText)

| Estado | Significado |
|--------|-------------|
| Pronto | idle, a espera |
| A ouvir... | STT iniciado |
| A ouvir: <parcial> | resultado parcial |
| A pensar... | cerebro a processar |
| A falar... | TTS em curso |
| Erro STT: <msg> | erro de reconhecimento |

## Notas sobre offline

- STT offline: requer modelo pt-PT instalado
  (Configuracoes > Google > Voz > Reconhecimento de voz offline)
- TTS offline: requer voz pt-PT instalada
  (Configuracoes > Acessibilidade > Text-to-speech)
- Sem modelo/voz: o Android pode usar rede ou falhar
- O cerebro Python e 100% offline em qualquer caso

## Alteracoes

- v1.0 (inicial): push-to-talk + TTS + estados visiveis


## Correcoes aplicadas apos teste

### Erro 12 (idioma nao suportado / indisponivel)

**Sintoma:** ao tocar no microfone, `Erro: erro desconhecido (12) (12)`.

**Causa:** `SpeechRecognizer.createOnDeviceSpeechRecognizer()` forca o motor
on-device da Google, que nao tinha o modelo pt-PT carregado no momento.

**Solucao:** fallback automatico. Se o reconhecedor on-device devolver
erro 12 ou 13, o manager destroi-o e recria com `createSpeechRecognizer()`
(motor padrao do sistema, que usa o pacote offline se instalado ou rede).

**Ficheiro alterado:** voice/stt/SpeechRecognizerManager.kt

**Logica do fallback:**
- Tentativa 1: on-device (API 31+)
- Se erro 12/13: destroy + recreate com createSpeechRecognizer()
- Se erro novamente: mostra erro ao utilizador
- `fallbackAttempted` garante que so tenta uma vez por sessao

**Resultado:** voz funcional no Samsung A14 5G.

### Nota sobre offline

O fallback pode usar rede se o pacote offline pt-PT nao estiver instalado.
Para 100% offline: instalar pacote pt-PT em
Definicoes > Google > Voz > Reconhecimento de voz offline.
O cerebro Python e sempre 100% offline.
