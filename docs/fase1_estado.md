# FASE 1 — Fundação: estado

## Concluído nesta iteração

| Item | Estado | Evidência |
|---|---|---|
| Projeto open source (LICENSE MIT, README, SECURITY) | Concluído | ficheiros na raiz |
| Memória cifrada AES-256-GCM (chave no Android Keystore) | Implementado | `memory/EncryptedMemoryBridge.kt`; testes Python da store (`test_memory.py`) |
| Migração da memória antiga em texto simples | Implementado | `EncryptedMemoryBridge.load()` |
| Falha de escrita da memória reportada | Implementado | `MemoryStorage.save_failed`; teste |
| Reconhecimento sem acentos (voz pt-PT) | Implementado | `classifier.classify` usa `norm()`; testes |
| Correção de correspondência de apps ("config" abria Instagram) | Corrigido | `AppRegistry.kt` |
| Modo de teste ADB (só DEBUG) | Implementado | `MainActivity.handleDebugIntent` |
| Suite ADB (19 casos) | **Executada no SM-A145F (Android 15): 19/19 OK** (verifica tipo e texto) | `tests/adb/report.md` |
| Checklist manual (12 itens) | Criada, **não executada** | `tests/adb/manual_checklist.md` |
| Auditoria da VPS (só leitura) | Criada, **não executada** | `docs/vps/auditoria_vps.sh` |

## Não concluído (não é possível sem o telemóvel ou a VPS)

- Checklist manual (notificações, SIM, voz, interrupção, notícias, memória após reinício, ícone): por executar.
- A suite ADB confirma o texto da resposta, não o envio real. T13 mostra que a app de SMS foi preparada, não que a mensagem chegou. T14 só confirma que o KAIRO pergunta o SIM, não que a chamada foi feita.
- T08 e T09 testam o caso "sem servidor" e "sem acesso às notificações", não notícias reais nem leitura de notificações.
- Auditoria real da VPS: aguarda o output do script.
- Testes Kotlin (`app/src/test`): ainda não existem.
- Conversação contínua, palavra de ativação e acessibilidade: ficam para as fases 2 e 4.

## Como validar

1. CI verde (compilação do APK com o código novo).
2. `bash tests/adb/adb_suite.sh --install <apk>` no telemóvel; enviar `tests/adb/report.md`.
3. Preencher `tests/adb/manual_checklist.md`.
4. Executar `docs/vps/auditoria_vps.sh` na VPS e enviar o ficheiro.
