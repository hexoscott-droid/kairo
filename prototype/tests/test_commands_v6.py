"""Tests for KAIRO 2.0 local modules: timers, SIM, settings, media, network."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "brain"))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "python"))

from kairo_brain import pipeline
from kairo_brain.classifier import classify, COMANDO_ANDROID


def action_of(text):
    r = classify(text)
    assert r.intent == COMANDO_ANDROID, (text, r)
    ex = r.extracted or {}
    return ex.get("action"), ex.get("target", "")


cases = [
    ("Cria um temporizador de 5 minutos.", "SET_TIMER", "300"),
    ("Temporizador de 1 hora", "SET_TIMER", "3600"),
    ("Quais os meus temporizadores?", "LIST_TIMERS", ""),
    ("Cancela o temporizador.", "CANCEL_TIMER", "proximo"),
    ("Que SIM tenho?", "GET_SIM_INFO", ""),
    ("Mostra os SIM ativos", "GET_SIM_INFO", ""),
    ("Aumenta o volume", "SET_VOLUME", "aumentar"),
    ("Baixa o volume", "SET_VOLUME", "baixar"),
    ("Silencia", "SET_VOLUME", "silenciar"),
    ("Poe o volume a 50", "SET_VOLUME", "50"),
    ("Qual e o volume?", "GET_VOLUME", ""),
    ("Pausa a musica", "MEDIA_PAUSE", ""),
    ("Continua a musica", "MEDIA_PLAY", ""),
    ("Proxima musica", "MEDIA_NEXT", ""),
    ("Musica anterior", "MEDIA_PREVIOUS", ""),
    ("Abre as definicoes de Wi-Fi", "OPEN_SETTINGS", "wifi"),
    ("Abre o Bluetooth", "OPEN_SETTINGS", "bluetooth"),
    ("Tenho internet?", "GET_CONNECTIVITY", ""),
    ("Qual e o estado da rede?", "GET_CONNECTIVITY", ""),
]
for text, expected_action, expected_target in cases:
    action, target = action_of(text)
    assert action == expected_action, (text, action, expected_action)
    assert target == expected_target, (text, target, expected_target)

# A real app command must still be an app open, not a system settings shortcut.
action, target = action_of("Abre o WhatsApp")
assert action == "OPEN_APP" and target == "whatsapp", (action, target)

# Alarm flow from the request still works.
r = classify("Acorda-me às 10:30.")
assert r.intent == COMANDO_ANDROID and r.extracted["action"] == "SET_ALARM", r
assert r.extracted["target"] == "10:30", r

# Pipeline returns the new actions to Android.
pipeline._PIPELINE = None
out = pipeline.handle_for_android("Cria um temporizador de 2 minutos")
assert out["action"] == "SET_TIMER" and out["target"] == "120", out

out = pipeline.handle_for_android("Aumenta o volume")
assert out["action"] == "SET_VOLUME" and out["target"] == "aumentar", out

# Natural confirmation and refusal still work after the new commands.
r = classify("Sim.")
assert r.intent == "CONFIRMACAO_SIM", r
r = classify("Não quero.")
assert r.intent == "CONFIRMACAO_NAO", r

print("OK: test_commands_v6.py — todos os casos passaram")
