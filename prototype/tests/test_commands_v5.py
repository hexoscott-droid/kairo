"""Tests for natural confirmations, alarm timing and context reset."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "brain"))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))

from kairo_brain import pipeline
from kairo_brain.classifier import (
    classify, COMANDO_ANDROID, CONFIRMACAO_SIM, CONFIRMACAO_NAO, AMBIGUA,
)


def _val(r, key):
    return (r.extracted or {}).get(key)


def fresh():
    pipeline._PIPELINE = None


# Natural confirmations with accents and punctuation.
for text in ("Sim.", "Pode fazer.", "Está bem", "Confirmo", "Claro", "Faz isso", "OK"):
    r = classify(text)
    assert r.intent == CONFIRMACAO_SIM, (text, r)

for text in ("Não.", "Cancela", "Deixa estar", "Não quero"):
    r = classify(text)
    assert r.intent == CONFIRMACAO_NAO, (text, r)

# Other sentences are not confirmations.
for text in ("Acorda-me às 10:30.", "O que me contas?", "Abre o WhatsApp"):
    r = classify(text)
    assert r.intent not in (CONFIRMACAO_SIM, CONFIRMACAO_NAO), (text, r)

# Requested example alarm command.
r = classify("Acorda-me às 10:30.")
assert r.intent == COMANDO_ANDROID, r
assert _val(r, "action") == "SET_ALARM" and _val(r, "target") == "10:30", r

# Follow-up works directly after the alarm command.
fresh()
first = pipeline.handle_for_android("Acorda-me às 10:30.")
assert first["action"] == "SET_ALARM" and first["target"] == "10:30", first
follow = pipeline.handle_for_android("Quanto tempo falta?")
assert follow["action"] == "ALARM_REMAINING" and follow["target"] == "10:30", follow

# A new general question does not continue the old alarm action.
fresh()
pipeline.handle_for_android("Acorda-me às 10:30.")
general = pipeline.handle_for_android("O que me contas?")
assert general["action"] == "", general
assert "alarme" not in general["text"].lower(), general
after = pipeline.handle_for_android("E agora?")
assert after["kind"] == "ASK_CLARIFICATION", after
old_alarm = pipeline.handle_for_android("Quanto tempo falta?")
assert old_alarm["kind"] == "ASK_CLARIFICATION", old_alarm

print("OK: test_commands_v5.py — todos os casos passaram")
