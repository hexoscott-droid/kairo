"""Tests for classifier v2."""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "brain"))

from classifier import (
    classify, Classified, COMANDO_ANDROID, CONVERSA, PESQUISA,
    MEMORIA_ESCRITA, MEMORIA_LEITURA, MEMORIA_ESQUECE, AMBIGUA,
    FORA_DE_ESCOPO, CONFIRMACAO_SIM, CONFIRMACAO_NAO,
)
from context import Context


def _val(r, key):
    return (r.extracted or {}).get(key)


cases_actions = [
    ("abre o WhatsApp", "OPEN_APP", "whatsapp"),
    ("abrir o whatsapp", "OPEN_APP", "whatsapp"),
    ("abri o whatsapp", "OPEN_APP", "whatsapp"),
    ("podes abrir o YouTube", "OPEN_APP", "youtube"),
    ("quero abrir o instagram", "OPEN_APP", "instagram"),
    ("vai ao WhatsApp", "OPEN_APP", "whatsapp"),
    ("entra no chrome", "OPEN_APP", "chrome"),
    ("abre la o spotify", "OPEN_APP", "spotify"),
    ("inicia o facebook", "OPEN_APP", "facebook"),
    ("fecha o YouTube", "CLOSE_APP", "youtube"),
    ("liga para 912345678", "CALL", "912345678"),
    ("chama o 912345678", "CALL", "912345678"),
    ("faz uma chamada ao 912345678", "CALL", "912345678"),
    ("qual a bateria", "GET_BATTERY", ""),
    ("quanta bateria tenho", "GET_BATTERY", ""),
    ("que horas sao", "GET_TIME", ""),
    ("que dia e hoje", "GET_DATE", ""),
]

for text, expected_action, expected_target in cases_actions:
    r = classify(text)
    assert r.intent == COMANDO_ANDROID, f"{text!r}: got {r.intent}"
    assert _val(r, "action") == expected_action, \
        f"{text!r}: action {_val(r, 'action')} != {expected_action}"
    assert _val(r, "target") == expected_target, \
        f"{text!r}: target {_val(r, 'target')} != {expected_target}"

# Context references
ctx = Context()
ctx.last_target = "whatsapp"
r = classify("abre-o", ctx)
assert r.intent == COMANDO_ANDROID and _val(r, "action") == "OPEN_APP"
assert _val(r, "target") == "whatsapp"

r = classify("fecha-o", ctx)
assert _val(r, "action") == "CLOSE_APP" and _val(r, "target") == "whatsapp"

r = classify("abre isso", ctx)
assert _val(r, "action") == "OPEN_APP" and _val(r, "target") == "whatsapp"

# Memory write/read/delete
r = classify("lembra-te que gosto de cafe")
assert r.intent == MEMORIA_ESCRITA and _val(r, "fact") == "gosto de cafe"

r = classify("o que te disse sobre cafe")
assert r.intent == MEMORIA_LEITURA and _val(r, "keyword") == "cafe"

r = classify("lembras-te do que te disse sobre aniversario")
assert r.intent == MEMORIA_LEITURA and _val(r, "keyword") == "aniversario"

r = classify("esquece o cafe")
assert r.intent == MEMORIA_ESQUECE and _val(r, "keyword") == "cafe"

r = classify("apaga tudo")
assert r.intent == MEMORIA_ESQUECE and _val(r, "keyword") == "tudo"

# Confirmations
r = classify("sim")
assert r.intent == CONFIRMACAO_SIM
r = classify("nao")
assert r.intent == CONFIRMACAO_NAO

# Chat
for t in ("ola", "bom dia", "obrigado", "como estas"):
    r = classify(t)
    assert r.intent == CONVERSA, f"{t!r}: got {r.intent}"

# Out of scope
r = classify("compra-me um bilhete")
assert r.intent == FORA_DE_ESCOPO

# Natural confirmation phrase (also handled locally by the Android state machine).
r = classify("faz isso")
assert r.intent == CONFIRMACAO_SIM

# Ambiguous
for t in ("xyzabc", "aquilo", "talvez amanha"):
    r = classify(t)
    assert r.intent == AMBIGUA, f"{t!r}: got {r.intent}"

print("OK: test_classifier_v2.py — todos os casos passaram")
