"""Tests for the v3 local commands (screen, notifications, navigation, message, alarm)."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "brain"))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))

from kairo_brain import pipeline

CASES = [
    ("le o ecra", "READ_SCREEN", "", ""),
    ("lê o ecrã", "READ_SCREEN", "", ""),
    ("o que está no ecrã", "READ_SCREEN", "", ""),
    ("lê as notificações", "READ_NOTIFICATIONS", "", ""),
    ("que notificações tenho", "READ_NOTIFICATIONS", "", ""),
    ("volta atrás", "GO_BACK", "", ""),
    ("vai para o início", "GO_HOME", "", ""),
    ("prepara uma mensagem para o João a dizer olá", "PREPARE_MESSAGE", "joao", "ola"),
    ("envia mensagem para 912345678: bom dia", "PREPARE_MESSAGE", "912345678", "bom dia"),
    ("prepara uma chamada para o João", "CALL", "joao", ""),
    ("cria um alarme para as 7:30", "SET_ALARM", "07:30", ""),
    ("acorda-me às 6h05", "SET_ALARM", "06:05", ""),
    ("consulta as horas", "GET_TIME", "", ""),
]

for text, action, target, message in CASES:
    result = pipeline.handle_for_android(text)
    assert result["action"] == action, (text, result)
    assert result["target"] == target, (text, result)
    assert result.get("message", "") == message, (text, result)

# Original app commands still work.
assert pipeline.handle_for_android("abre o WhatsApp")["action"] == "OPEN_APP"
assert pipeline.handle_for_android("que horas são")["action"] == "GET_TIME"
assert pipeline.handle_for_android("esquece o cafe")["action"] == ""
assert pipeline.handle_for_android("apaga tudo")["action"] == ""

# Invalid alarm is never turned into an invented time.
bad = pipeline.handle_for_android("cria um alarme para as 25:99")
assert bad["action"] != "SET_ALARM"

print("OK: test_commands_v3.py — todos os casos passaram")
