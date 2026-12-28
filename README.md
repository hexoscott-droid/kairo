# KAIRO

Assistente pessoal Android de código aberto, com voz em português de Moçambique.
O cérebro corre localmente em Python (Chaquopy); o telemóvel executa apenas ações autorizadas.

**Estado:** em desenvolvimento. Ver [`docs/audit/fase0_auditoria.md`](docs/audit/fase0_auditoria.md)
para o estado real de cada funcionalidade.

## Princípios

- Não executa código gerado pelo modelo. Só ferramentas registadas em `tools.py`.
- Confirmação antes de qualquer ação com efeito externo (chamadas, mensagens).
- Nunca diz que uma ação foi feita sem verificar o resultado.
- Não contorna permissões nem bloqueios do Android.
- Memória do utilizador cifrada (AES-256-GCM, chave no Android Keystore).

## Estrutura

```
app/src/main/java/com/kairo/android/   Android: voz, controlo, notificações, memória cifrada
app/src/main/python/kairo_brain/       cérebro: intenções, contexto, memória, mensagens, notícias
tests/python/                          testes do cérebro (unittest, sem dependências)
tests/adb/                             testes físicos via ADB + checklist manual
docs/                                  auditoria, implementação por fase, VPS
```

## Compilar

Requisitos: JDK 17, Android SDK (platform 34), Python 3.11.

```bash
python3 -m unittest discover -s tests/python -p "test_*.py"   # testes do cérebro
./gradlew assembleDebug                                       # APK de depuração
```

O CI (`.github/workflows/build-apk.yml`) executa os testes e gera o APK em cada push.
O APK fica no separador **Actions → execução → Artifacts**.

Endereço do servidor de notícias (opcional): `-PKAIRO_NEWS_BASE_URL=https://...`.

## Testar no telemóvel (ADB)

```bash
bash tests/adb/adb_suite.sh --install app/build/outputs/apk/debug/app-debug.apk
bash tests/adb/adb_suite.sh --reboot       # inclui teste de memória após reinício
```

O modo de teste só existe em builds DEBUG. Os resultados ficam em `tests/adb/report.md`.
Os testes que dependem de acessos (notificações, SIM, servidor) estão em
[`tests/adb/manual_checklist.md`](tests/adb/manual_checklist.md).

## Licença

MIT — ver [LICENSE](LICENSE). Contribuições são bem-vindas: abra um *issue* ou *pull request*.
Para vulnerabilidades, ver [SECURITY.md](SECURITY.md).
