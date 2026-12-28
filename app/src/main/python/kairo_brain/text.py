"""Normalizacao de texto em portugues (sem acentos, minusculas, sem pontuacao)."""
import re
import unicodedata


def norm(text: str) -> str:
    t = unicodedata.normalize("NFKD", (text or "").lower())
    t = "".join(c for c in t if not unicodedata.combining(c))
    t = re.sub(r"[^\w\s+]", " ", t)
    return " ".join(t.split())
