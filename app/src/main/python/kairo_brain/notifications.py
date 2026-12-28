"""Filtragem e leitura de notificacoes (dados reais vindos do NotificationListenerService)."""
from typing import List, Optional

from .text import norm

APP_ALIASES = {
    "whatsapp": ("whatsapp", "whats", "watsap", "whatsap", "zap"),
    "instagram": ("instagram", "insta"),
    "facebook": ("facebook", "messenger"),
    "telegram": ("telegram",),
    "gmail": ("gmail", "email", "correio"),
    "mensagens": ("mensagens", "sms"),
}
APP_PACKAGES = {
    "whatsapp": ("com.whatsapp", "com.whatsapp.w4b"),
    "instagram": ("com.instagram.android",),
    "facebook": ("com.facebook.katana", "com.facebook.orca"),
    "telegram": ("org.telegram.messenger",),
    "gmail": ("com.google.android.gm",),
    "mensagens": ("com.google.android.apps.messaging", "com.samsung.android.messaging"),
}
SYSTEM_PACKAGES = {"android", "com.android.systemui", "com.android.providers.downloads"}
CHUNK = 3
LINE_MAX = 220


def app_key_from_text(text: Optional[str]) -> Optional[str]:
    """Devolve a chave canonica (ex.: 'whatsapp') se o texto mencionar uma app conhecida."""
    if not text:
        return None
    words = norm(text).split()
    for key, aliases in APP_ALIASES.items():
        if any(w in aliases for w in words):
            return key
    return None


def parse_mode(text: Optional[str]) -> Optional[str]:
    t = norm(text or "")
    if not t:
        return None
    if any(w in t.split() for w in ("todas", "todos", "tudo")):
        return "all"
    if any(w in t for w in ("recente", "recentes", "ultima", "ultimas", "ultimo")):
        return "recent"
    return None


def _matches(n: dict, app: str) -> bool:
    key = app_key_from_text(app) if app else None
    if key:
        if n["package"] in APP_PACKAGES.get(key, ()):
            return True
    a = norm(app)
    return bool(a) and (a in norm(n["label"]) or a in norm(n["package"]))


def select(notifications: List[dict], app: Optional[str], mode: str) -> List[dict]:
    items = []
    for n in notifications:
        if n["package"] in SYSTEM_PACKAGES:
            continue
        if not (n["title"] or n["text"]):
            continue
        if app and not _matches(n, app):
            continue
        items.append(n)
    items.sort(key=lambda x: x["time"], reverse=True)
    if mode == "recent":
        items = items[:CHUNK]
    return items


def line_for(n: dict, with_label: bool = True) -> str:
    body = ": ".join(p for p in (n["title"], n["text"]) if p)
    if len(body) > LINE_MAX:
        body = body[:LINE_MAX].rsplit(" ", 1)[0] + "..."
    if body[-1:] not in ".!?":
        body += "."
    if with_label:
        return f"De {n['label']}, {body}"
    return body
