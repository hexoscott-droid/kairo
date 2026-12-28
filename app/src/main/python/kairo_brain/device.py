"""
KAIRO Brain - Estado do dispositivo fornecido pela camada Android.

O Kotlin envia um snapshot (SIMs disponiveis, acesso a notificacoes,
notificacoes recentes, endereco do servidor de noticias). O cerebro nunca
inventa estes dados: se nao vierem, a funcionalidade diz que nao esta disponivel.
"""
from dataclasses import dataclass, field
from typing import Any, Dict, List
import json

MAX_NOTIFICATIONS = 100


@dataclass
class DeviceState:
    sims: List[Dict[str, Any]] = field(default_factory=list)
    notification_access: bool = False
    notifications: List[Dict[str, Any]] = field(default_factory=list)
    news_base_url: str = ""


_STATE = DeviceState()


def current() -> DeviceState:
    return _STATE


def update(payload) -> DeviceState:
    """Aceita um dict ou uma string JSON. Campos invalidos sao ignorados."""
    global _STATE
    data = json.loads(payload) if isinstance(payload, str) else (payload or {})
    sims = []
    for i, s in enumerate(data.get("sims") or []):
        label = str((s or {}).get("label") or "").strip()
        sims.append({"index": int(s.get("index", i)) if isinstance(s, dict) else i,
                     "label": label})
    notifs = []
    for n in data.get("notifications") or []:
        if not isinstance(n, dict):
            continue
        notifs.append({
            "package": str(n.get("package") or ""),
            "label": str(n.get("label") or n.get("package") or "").strip(),
            "title": str(n.get("title") or "").strip(),
            "text": str(n.get("text") or "").strip(),
            "time": int(n.get("time") or 0),
        })
    notifs.sort(key=lambda x: x["time"], reverse=True)
    _STATE = DeviceState(
        sims=sims,
        notification_access=bool(data.get("notification_access", False)),
        notifications=notifs[:MAX_NOTIFICATIONS],
        news_base_url=str(data.get("news_base_url") or "").strip(),
    )
    return _STATE
