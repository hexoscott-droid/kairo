"""
KAIRO Brain - Classifier
Version: 1.0
Python: 3.10+

Classificador de intencoes offline (regras, PT-PT).
Limiares Q5: >=0.90 directo; 0.70..0.89 confirm; 0.40..0.69 clarify; <0.40 refuse.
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


def classify(text: str) -> Classified:
    t = text.strip()
    if not t:
        return Classified(AMBIGUA, 0.20, text)

    m = re.match(r"^(?:abre|abrir)\s+(?:o |a )?(.+)$", t, re.IGNORECASE)
    if m:
        return Classified(COMANDO_ANDROID, 0.95, text,
                          {"action": "OPEN_APP", "target": m.group(1).strip()})

    m = re.match(r"^(?:fecha|fechar)\s+(?:o |a )?(.+)$", t, re.IGNORECASE)
    if m:
        return Classified(COMANDO_ANDROID, 0.95, text,
                          {"action": "CLOSE_APP", "target": m.group(1).strip()})

    m = re.match(r"^(?:liga|chama)\s+(?:o |a |para o |para a )?(.+)$", t, re.IGNORECASE)
    if m:
        return Classified(COMANDO_ANDROID, 0.80, text,
                          {"action": "CALL", "target": m.group(1).strip()})

    if re.search(r"\b(?:que horas|horas sao|que dia|bateria)\b", t, re.IGNORECASE):
        return Classified(PERGUNTA_INFO, 0.95, text)

    if re.search(r"^(?:lembra-te|guarda|memoriza)\b", t, re.IGNORECASE):
        return Classified(MEMORIA_ESCRITA, 0.92, text)

    if re.search(r"(?:lembras-te|o que te disse)", t, re.IGNORECASE):
        return Classified(MEMORIA_LEITURA, 0.90, text)

    if re.search(r"^(?:pesquisa|procura|o que e)\b", t, re.IGNORECASE):
        return Classified(PESQUISA, 0.85, text)

    if re.search(r"^(?:ola|oi|bom dia|boa tarde|boa noite|obrigado|como estas)\b",
                 t, re.IGNORECASE):
        return Classified(CONVERSA, 0.90, text)

    if re.search(r"^(?:compra|reserva|encomenda)", t, re.IGNORECASE):
        return Classified(FORA_DE_ESCOPO, 0.85, text)

    return Classified(AMBIGUA, 0.30, text)
