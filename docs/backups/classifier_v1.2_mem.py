"""
KAIRO Brain - Classifier
Version: 1.2
Python: 3.10+

Classificador de intencoes offline (regras, PT-PT).
Limiares Q5: >=0.90 directo; 0.70..0.89 confirm; 0.40..0.69 clarify; <0.40 refuse.

v1.2: extrai fact (MEMORIA_ESCRITA) e keyword (MEMORIA_LEITURA).
"""

import re
from dataclasses import dataclass
from typing import Optional

THRESHOLD_DIRECT = 0.90
THRESHOLD_EXECUTE = 0.70
THRESHOLD_REFUSE = 0.40

CONVERSA = "CONVERSA"
PERGUNTA_INFO = "PERGUNTA_INFO"
COMANDO_ANDROID = "COMANDO_ANDROID"
PESQUISA = "PESQUISA"
MEMORIA_ESCRITA = "MEMORIA_ESCRITA"
MEMORIA_LEITURA = "MEMORIA_LEITURA"
AMBIGUA = "AMBIGUA"
FORA_DE_ESCOPO = "FORA_DE_ESCOPO"


@dataclass(frozen=True)
class Classified:
    intent: str
    confidence: float
    raw: str
    extracted: Optional[dict] = None


ABRIR_VERBOS = (
    "abre", "abrir", "abri", "inicia", "iniciar", "lanca", "lancar",
    "entra", "entrar", "abre la", "abre-me", "abre me",
    "podes abrir", "pode abrir", "quero abrir", "queria abrir",
)

FECHAR_VERBOS = (
    "fecha", "fechar", "fechar la", "podes fechar", "quero fechar",
)

LIGAR_VERBOS = (
    "liga", "ligar", "chama", "chamar", "telefona", "telefonar",
    "faz uma chamada", "faz chamada", "ligar a", "liga a", "liga para",
    "podes ligar", "quero ligar",
)

PESQUISA_VERBOS = (
    "pesquisa", "pesquisar", "procura", "procurar", "busca", "buscar",
    "o que e", "o que sao",
)

ARTICULOS = ("o ", "a ", "os ", "as ", "para o ", "para a ", "para ")

_WRITE_MEM_RE = re.compile(
    r"^(?:lembra[- ]te|guarda|memoriza|nao\s+esquecas)\s+(?:que\s+)?(.+)$"
)

_READ_MEM_RES = [
    re.compile(
        r"^(?:lembras[- ]te|lembraste)\s+(?:do\s+)?que\s+te\s+disse"
        r"(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"
    ),
    re.compile(
        r"^o\s+que\s+te\s+disse(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"
    ),
    re.compile(
        r"^o\s+que\s+te\s+pedi(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"
    ),
    re.compile(
        r"^lembras[- ]te\s+(?:de|do|da|sobre|acerca\s+de)\s+(.+)$"
    ),
]


def _strip_prefix(t, prefixos):
    for p in prefixos:
        if t.startswith(p + " ") or t == p:
            return t[len(p):].strip()
    return None


def _strip_artigos(t):
    changed = True
    while changed:
        changed = False
        for a in ARTICULOS:
            if t.startswith(a):
                t = t[len(a):].strip()
                changed = True
    return t


def classify(text: str) -> Classified:
    t = text.strip().lower()
    if not t:
        return Classified(AMBIGUA, 0.20, text)

    rest = _strip_prefix(t, ABRIR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.95, text,
                              {"action": "OPEN_APP", "target": target})

    rest = _strip_prefix(t, FECHAR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.95, text,
                              {"action": "CLOSE_APP", "target": target})

    rest = _strip_prefix(t, LIGAR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.85, text,
                              {"action": "CALL", "target": target})

    if re.search(r"\b(?:que horas|horas sao|que dia|bateria|estado da bateria)\b", t):
        return Classified(PERGUNTA_INFO, 0.95, text)

    m = _WRITE_MEM_RE.match(t)
    if m:
        fact = m.group(1).strip()
        if fact:
            return Classified(MEMORIA_ESCRITA, 0.92, text, {"fact": fact})

    for pat in _READ_MEM_RES:
        m = pat.match(t)
        if m:
            kw = None
            try:
                if m.group(1):
                    kw = m.group(1).strip()
            except IndexError:
                pass
            extracted = {"keyword": kw} if kw else None
            return Classified(MEMORIA_LEITURA, 0.90, text, extracted)

    rest = _strip_prefix(t, PESQUISA_VERBOS)
    if rest is not None and rest.strip():
        return Classified(PESQUISA, 0.85, text)

    if re.search(
        r"^(?:ola|oi|bom dia|boa tarde|boa noite|obrigado|obrigada|"
        r"como estas|como tas|tudo bem|hey|ei)\b", t
    ):
        return Classified(CONVERSA, 0.90, text)

    if re.search(r"^(?:compra|comprar|reserva|reservar|encomenda|encomendar)", t):
        return Classified(FORA_DE_ESCOPO, 0.85, text)

    return Classified(AMBIGUA, 0.30, text)
