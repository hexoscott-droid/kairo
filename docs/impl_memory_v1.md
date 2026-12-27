# Memoria de longo prazo v1.0

**Data:** apos controlo Android
**Estado:** implementado, aguarda teste

## Objetivo

Fechar o bug funcional: o cerebro respondia "Anotado" a
"lembra-te que X" mas nao guardava nada.

## Decisoes aplicadas

- M1: JSON em ficheiro local (kairo_memory.json)
- M2: filesDir da app (privado, sobrevive a reinicios)
- M3: substring search por keyword; sem keyword -> ultimo facto
- M4: limite 100 factos (FIFO)
- M5: sem encriptacao (privado da app)

## Ficheiros criados

- app/src/main/python/kairo_brain/memory.py

## Ficheiros atualizados

- classifier.py: extrai "fact" de MEMORIA_ESCRITA e "keyword" de MEMORIA_LEITURA
- generator.py: guarda em disco (ESCRITA), procura por keyword (LEITURA)
- pipeline.py: handle_for_android(text, files_dir=None) inicializa memoria
- MainActivity.kt: passa this.filesDir.absolutePath ao Python

## Formato do ficheiro (kairo_memory.json)

    {"facts": ["gosto de cafe", "o meu aniversario e amanha"]}

Localizacao no telefone:
    /data/data/com.kairo.android/files/kairo_memory.json

## Padroes reconhecidos (escrita)

- "lembra-te que X" / "lembra te que X" -> fact = X
- "guarda que X" -> fact = X
- "memoriza X" -> fact = X
- "nao esquecas que X" -> fact = X

## Padroes reconhecidos (leitura)

- "o que te disse sobre X" -> keyword = X
- "lembras-te do que te disse sobre X" -> keyword = X
- "o que te disse" -> keyword = None (ultimo facto)
- "o que te pedi sobre X" -> keyword = X
- "lembras-te do X" -> keyword = X

## Respostas

| Caso | Resposta |
|------|----------|
| Escrita com fact | "Anotado: <fact>, Senhor." |
| Escrita sem fact | "Anotado, Senhor." |
| Leitura com match | "Lembro-me: <fact>, Senhor." |
| Leitura sem match | "Nao me lembro de nada sobre isso, Senhor." |
| Sem memoria (files_dir None) | "Nao consigo aceder a memoria, Senhor." |

## Backups

- docs/backups/classifier_v1_voice.py
- docs/backups/generator_v1_voice.py
- docs/backups/pipeline_v1_voice.py
- docs/backups/MainActivity_v1_control.kt

## Alteracoes

- v1.0 (inicial): memoria de longo prazo com JSON local.
