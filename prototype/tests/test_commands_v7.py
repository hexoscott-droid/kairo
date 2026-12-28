"""Tests for KAIRO 3.0 local tools: calendar, web search and task commands."""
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
    ("Que compromissos tenho hoje?", "LIST_CALENDAR_EVENTS", "hoje"),
    ("Mostra a minha agenda", "LIST_CALENDAR_EVENTS", "proximos"),
    ("Tenho compromissos esta semana?", "LIST_CALENDAR_EVENTS", "semana"),
    ("Pesquisa no google horario dos autocarros", "WEB_SEARCH", "horario dos autocarros"),
    ("Pesquisa na internet tempo em Maputo", "WEB_SEARCH", "tempo em maputo"),
    ("Que tarefas tenho?", "LIST_TASKS", ""),
    ("Cancela a tarefa", "CANCEL_TASK", ""),
]
for text, expected_action, expected_target in cases:
    action, target = action_of(text)
    assert action == expected_action, (text, action, expected_action)
    assert target == expected_target, (text, target, expected_target)

# A general search still goes to the AI brain, not the browser command.
r = classify("Pesquisa sobre a historia de Mocambique")
assert r.intent != COMANDO_ANDROID, r

# KAIRO 2.0 commands remain intact.
action, target = action_of("Acorda-me as 10:30")
assert (action, target) == ("SET_ALARM", "10:30"), (action, target)
action, target = action_of("Cria um temporizador de 5 minutos")
assert (action, target) == ("SET_TIMER", "300"), (action, target)
action, target = action_of("Que SIM tenho?")
assert (action, target) == ("GET_SIM_INFO", ""), (action, target)

pipeline._PIPELINE = None
out = pipeline.handle_for_android("Que compromissos tenho hoje?")
assert out["action"] == "LIST_CALENDAR_EVENTS" and out["target"] == "hoje", out
out = pipeline.handle_for_android("Pesquisa no navegador farmacias de Maputo")
assert out["action"] == "WEB_SEARCH" and out["target"] == "farmacias de maputo", out
out = pipeline.handle_for_android("Cancela a tarefa")
assert out["action"] == "CANCEL_TASK", out

print("OK: test_commands_v7.py - todos os casos passaram")
