# FASE 2 — Voz: estado

Critérios (docs/audit/fase0_auditoria.md, secção 5):
| Critério | Estado |
|---|---|
| Conversa contínua sem tocar no botão | **Implementado** (microfone reabre após cada resposta; sai com "para de ouvir", "até logo" ou toque no microfone). Por verificar no telemóvel. |
| Interrupção < 300 ms (medida) | **Não medido.** Tocar no microfone interrompe a fala. Não se ouve enquanto fala (evita eco). Sem medição, não se afirma o limite. |
| Palavra de ativação (só se suportada) | **Não implementado.** |
| Testes físicos de 10 comandos de voz | **Por fazer** (exige o telemóvel). |
| Comandos "mais devagar", "mais depressa", "repete" | **Implementado**; parser testado (`kairo_brain/voice_control.py`, `tests/python/test_voice_control.py`). |
| "explica melhor", "volta atrás" | **Não implementado.** |
| Seleção de voz | **Não implementado** (só pt-PT). |

Verificado: 78 testes Python OK; CI do commit 9c8a506 compilou o APK.
Por verificar: toda a parte Android de voz (conversa contínua, velocidade, interrupção) no telemóvel.
