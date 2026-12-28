"""Tests for command classification, alarm follow-ups and news limits."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "brain"))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))

from kairo_brain import pipeline
from kairo_brain.classifier import classify, COMANDO_ANDROID, NOTICIAS, AMBIGUA
from kairo_brain.context import Context


def _val(r, key):
    return (r.extracted or {}).get(key)


def fresh():
    pipeline._PIPELINE = None


# 1. Open-app commands, including all requested variants.
for text in ("Abrir WhatsApp", "Abre o WhatsApp", "Iniciar WhatsApp", "abre o whatsapp",
             "inicia o whatsapp", "liga o whatsapp"):
    r = classify(text)
    assert r.intent == COMANDO_ANDROID, (text, r)
    assert _val(r, "action") == "OPEN_APP", (text, r)
    assert _val(r, "target").lower() == "whatsapp", (text, r)

# Call and message commands stay structured and distinct.
r = classify("Ligar para João")
assert _val(r, "action") == "CALL" and _val(r, "target").lower() == "joão", r
r = classify("Preparar mensagem para João")
assert _val(r, "action") == "PREPARE_MESSAGE" and _val(r, "target").lower() == "joao", r

# Device commands.
for text, action in (
    ("Ler notificações", "READ_NOTIFICATIONS"),
    ("Ler o ecrã", "READ_SCREEN"),
    ("Voltar", "GO_BACK"),
    ("Ir para o início", "GO_HOME"),
):
    r = classify(text)
    assert r.intent == COMANDO_ANDROID and _val(r, "action") == action, (text, r)

# 2. Alarms: create, list, cancel, repeat.
create_cases = [
    ("Define um alarme para 09:30", "09:30", False),
    ("Define um alarme para as 09:30", "09:30", False),
    ("Cria um alarme para as 7:30", "07:30", False),
    ("Acorda-me às 6h05", "06:05", False),
    ("Cria um alarme para as 7:30 todos os dias", "07:30", True),
]
for text, target, repeat in create_cases:
    r = classify(text)
    assert r.intent == COMANDO_ANDROID and _val(r, "action") == "SET_ALARM", (text, r)
    assert _val(r, "target") == target, (text, r)
    assert bool(_val(r, "repeat")) is repeat, (text, r)

for text in ("Que alarmes tenho", "Consulta os alarmes", "Mostra os alarmes"):
    r = classify(text)
    assert _val(r, "action") == "LIST_ALARMS", (text, r)

r = classify("Cancela o alarme das 07:00")
assert _val(r, "action") == "CANCEL_ALARM" and _val(r, "target") == "07:00", r
r = classify("Cancela todos os alarmes")
assert _val(r, "action") == "CANCEL_ALARM" and _val(r, "target") == "todos", r
r = classify("Cancela o alarme")
assert _val(r, "action") == "CANCEL_ALARM" and _val(r, "target") == "proximo", r
r = classify("Repete o alarme das 07:00")
assert _val(r, "action") == "REPEAT_ALARM" and _val(r, "target") == "07:00", r

# Invalid alarm never becomes SET_ALARM.
bad = classify("Cria um alarme para as 25:99")
assert _val(bad, "action") != "SET_ALARM", bad

# 3. Contextual follow-ups in a continuous conversation.
fresh()
r1 = pipeline.handle_for_android("Define um alarme para 09:30")
assert r1["action"] == "SET_ALARM" and r1["target"] == "09:30", r1
r2 = pipeline.handle_for_android("Quanto tempo falta?")
assert r2["action"] == "ALARM_REMAINING" and r2["target"] == "09:30", r2
r3 = pipeline.handle_for_android("E agora?")
assert r3["action"] == "ALARM_REMAINING" and r3["target"] == "09:30", r3

# Without context, a follow-up asks for clarification instead of guessing.
fresh()
r = pipeline.handle_for_android("Quanto tempo falta?")
assert r["kind"] == "ASK_CLARIFICATION", r
assert "alarme" in r["text"].lower(), r

fresh()
r = pipeline.handle_for_android("E agora?")
assert r["kind"] == "ASK_CLARIFICATION", r

# 4. Incomplete commands ask for clarification.
fresh()
r = pipeline.handle_for_android("Alarme")
assert r["kind"] == "ASK_CLARIFICATION" and "horas" in r["text"].lower(), r

# 5. News: never invented; incomplete asks for the subject.
fresh()
r = pipeline.handle_for_android("Notícias")
assert r["kind"] == "ASK_CLARIFICATION", r
assert "assunto" in r["text"].lower(), r

fresh()
r = pipeline.handle_for_android("Notícias sobre política")
assert r["kind"] == "SPEAK", r
assert "tempo real" in r["text"].lower(), r
assert "fonte" in r["text"].lower(), r

# Daily repeat flag reaches the Android dictionary.
fresh()
out = pipeline.handle_for_android("Cria um alarme para as 7:30 todos os dias")
assert out["action"] == "SET_ALARM" and out["repeat"] is True, out

print("OK: test_commands_v4.py — todos os casos passaram")
