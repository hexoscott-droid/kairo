# Controlo do Telefone v1.0

**Data:** primeira implementacao de controlo
**Estado:** implementado, aguarda teste no telefone

## Decisoes aplicadas

- C1: OPEN_APP + CALL (via ACTION_DIAL)
- C2: tabela fixa (~22 apps) + PackageManager fallback por label
- C3: ACTION_DIAL (sem permissao)
- C4: nenhuma permissao nova necessaria
- C5: so TTS + status (com override de erro se execucao falhar)

## Ficheiros criados (Kotlin)

- control/ActionDispatcher.kt
- control/actions/AppRegistry.kt
- control/actions/AppLauncher.kt
- control/actions/DialerLauncher.kt
- control/permissions/PermissionGuard.kt (placeholder v1.0)

## Ficheiros atualizados

- MainActivity.kt (dispatch de intencoes + BrainResult)
- AndroidManifest.xml (+query LAUNCHER para package visibility)
- app/src/main/python/kairo_brain/pipeline.py (devolve action + target)

## Bridge Python -> Kotlin

handle_for_android(text) devolve agora:

    {
        "kind": "SPEAK_AND_ACT",
        "text": "A abrir WhatsApp.",
        "action": "OPEN_APP",
        "target": "WhatsApp"
    }

action e target sao "" (string vazia) quando nao ha intencao.
Escolha por "" em vez de None evita "None" literal em Kotlin.

## Fluxo de execucao

1. Utilizador fala/escreve
2. Cerebro classifica e devolve action + target
3. MainActivity chama ActionDispatcher.execute
4. Dispatcher escolhe handler (AppLauncher / DialerLauncher)
5. Se OK: TTS le a resposta original
6. Se falha: kind vira "ERROR" e TTS le mensagem clara

## AppRegistry (tabela fixa)

whatsapp, youtube, chrome, instagram, gmail,
camera/camara, telefone/phone, mensagens/messages,
definicoes/settings, calculadora/calculator,
relogio/clock, spotify, facebook, play store, maps, fotos/photos

Fallback: queryIntentActivities + match por label (case-insensitive).

## Package visibility (Android 11+)

Adicionado em AndroidManifest.xml:

    <queries>
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
    </queries>

Permite getLaunchIntentForPackage para qualquer app com icone.

## Limitacoes v1.0

- CALL com nome ("liga o Joao") falha: sem READ_CONTACTS.
  Mensagem TTS: "Nao consegui, Senhor: nao tenho numero para 'Joao'"
- CALL com numero ("liga 912345678"): abre discador com numero preenchido.
- CLOSE_APP nao suportado (retorna erro).
- Sem historico visual no ecra (so a ultima resposta).

## Backups

- docs/backups/MainActivity_v1_voice.kt
- docs/backups/pipeline_v1_voice.py

## Alteracoes

- v1.0 (inicial): OPEN_APP + CALL (ACTION_DIAL) implementados.
