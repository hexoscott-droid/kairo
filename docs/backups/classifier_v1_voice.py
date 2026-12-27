"""
KAIRO Brain - Classifier
Version: 1.1
Python: 3.10+

Classificador de intencoes offline (regras, PT-PT).
Limiares Q5: >=0.90 directo; 0.70..0.89 confirm; 0.40..0.69 clarify; <0.40 refuse.

v1.1: mais verbos, mais sinonimos, limpeza de artigos, tolerancia a erros STT.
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


# Verbos de abertura (PT-PT)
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


def _strip_prefix(t: str, prefixos) -> Optional[str]:
    """Remove um prefixo da lista se o texto comecar por ele."""
    for p in prefixos:
        if t.startswith(p + " ") or t == p:
            rest = t[len(p):].strip()
            return rest
    return None


def _strip_artigos(t: str) -> str:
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

    # --- COMANDO_ANDROID: ABRIR ---
    rest = _strip_prefix(t, ABRIR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.95, text,
                              {"action": "OPEN_APP", "target": target})

    # --- COMANDO_ANDROID: FECHAR ---
    rest = _strip_prefix(t, FECHAR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.95, text,
                              {"action": "CLOSE_APP", "target": target})

    # --- COMANDO_ANDROID: LIGAR ---
    rest = _strip_prefix(t, LIGAR_VERBOS)
    if rest is not None:
        target = _strip_artigos(rest).strip()
        if target:
            return Classified(COMANDO_ANDROID, 0.85, text,
                              {"action": "CALL", "target": target})

    # --- PERGUNTA_INFO ---
    if re.search(r"\b(?:que horas|horas sao|que dia|bateria|estado da bateria)\b", t):
        return Classified(PERGUNTA_INFO, 0.95, text)

    # --- MEMORIA_ESCRITA ---
    if re.search(r"^(?:lembra-te|lembra te|guarda|memoriza|nao esquecas)\b", t):
        return Classified(MEMORIA_ESCRITA, 0.92, text)

    # --- MEMORIA_LEITURA ---
    if re.search(r"(?:lembras-te|lembras te|o que te disse|o que te pedi)", t):
        return Classified(MEMORIA_LEITURA, 0.90, text)

    # --- PESQUISA ---
    rest = _strip_prefix(t, PESQUISA_VERBOS)
    if rest is not None and rest.strip():
        return Classified(PESQUISA, 0.85, text)

    # --- CONVERSA ---
    if re.search(r"^(?:ola|oi|bom dia|boa tarde|boa noite|obrigado|obrigada|"
                 r"como estas|como tas|tudo bem|hey|ei)\b", t):
        return Classified(CONVERSA, 0.90, text)

    # --- FORA_DE_ESCOPO ---
    if re.search(r"^(?:compra|comprar|reserva|reservar|encomenda|encomendar)", t):
        return Classified(FORA_DE_ESCOPO, 0.85, text)

    return Classified(AMBIGUA, 0.30, text)
