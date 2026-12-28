"""Interpretacao de pedidos de mensagem e chamada (numero, canal, texto, SIM)."""
import re
from typing import Optional

from .text import norm

SEND_VERB = re.compile(r"^(envia|enviar|manda|mandar|escreve|escrever)\b")
PHONE_RE = re.compile(r"(\+?\d[\d\s\-]{5,}\d)")


def normalize_msisdn(raw: Optional[str]) -> Optional[str]:
    """Numero moçambicano -> +258XXXXXXXXX. Devolve None se nao for valido."""
    digits = re.sub(r"\D", "", raw or "")
    if digits.startswith("00258"):
        digits = digits[2:]
    if len(digits) == 12 and digits.startswith("258"):
        digits = digits[3:]
    if len(digits) == 9 and digits[0] == "8":
        return "+258" + digits
    return None


def format_msisdn(e164: str) -> str:
    d = e164[4:] if e164.startswith("+258") else e164
    return f"+258 {d[0:2]} {d[2:5]} {d[5:9]}"


def is_send_request(raw: str) -> bool:
    t = norm(raw)
    if not SEND_VERB.match(t):
        return False
    return ("mensagem" in t or "sms" in t or "whatsapp" in t or "escreve" in t
            or bool(re.search(r"\bpara\s+\+?\d", t)))


def parse_message_request(raw: str) -> dict:
    """Extrai recipient, channel e text. Campos em falta ficam a None."""
    lower = raw.strip().lower()
    t = norm(raw)
    channel = None
    if "whatsapp" in t or "whats" in t:
        channel = "whatsapp"
    elif re.search(r"\bsms\b", t):
        channel = "sms"

    recipient = None
    text = None
    m = re.search(r"\bpara\s+", lower) or re.search(r"\b(?:ao|a)\s+(?=\+?\d)", lower)
    if m:
        rest = lower[m.end():]
        pm = PHONE_RE.search(rest)
        if pm:
            recipient = normalize_msisdn(pm.group(1)) or pm.group(1).strip()
            after = rest[pm.end():]
            tm = re.search(r":\s*(.+)$", after, re.S) or re.search(
                r"\b(?:com(?:\s+a\s+mensagem)?|dizendo|que\s+diz|a\s+dizer)\s*:?\s*(.+)$",
                after, re.S)
            if tm:
                # o grupo e um sufixo do texto em minusculas; mesmo comprimento no original
                text = raw.strip()[len(raw.strip()) - len(tm.group(1)):].strip(" \"'")
    return {"recipient": recipient, "channel": channel, "text": text or None}


def parse_call_request(raw: str) -> dict:
    """Extrai numero e SIM (0-based) de um pedido de chamada."""
    t = norm(raw)
    recipient = None
    pm = PHONE_RE.search(raw)
    if pm:
        recipient = normalize_msisdn(pm.group(1))
    sim_index = None
    m = re.search(r"\bsim\s*([12])\b", t)
    if m:
        sim_index = int(m.group(1)) - 1
    elif re.search(r"\b(primeiro|primeira)\s+sim\b", t):
        sim_index = 0
    elif re.search(r"\b(segundo|segunda)\s+sim\b", t):
        sim_index = 1
    return {"recipient": recipient, "sim_index": sim_index}
