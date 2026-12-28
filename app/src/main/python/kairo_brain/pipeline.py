"""KAIRO Brain - Pipeline v3 (app).

Ordem de tratamento de cada mensagem:
  1. ContextResolver: a mensagem responde ao estado atual? (sim/nao/2/continua/...)
  2. Classificador: que pedido novo e este?
  3. Gerador: produz o BrainOutput (pode abrir uma tarefa pendente).
"""
import json

from .contract import BrainOutput, Speak, SpeakAndAct, AskClarification, AskConfirmation, \
    NeedsPermission, Refuse, Error, output_kind
from .classifier import classify, COMMAND_INTENTS
from .context import Context
from .dialog import resolve, AWAITING_CHOICE
from .generator import generate, continue_task
from . import personality as P
from . import memory as MEM
from . import device as DEV

_FORBIDDEN = str.maketrans({"#": " ", "*": " ", "`": " ", "\u2022": " "})


def _speakable(text: str) -> str:
    return " ".join(text.translate(_FORBIDDEN).split())


class Pipeline:
    def __init__(self):
        self.context = Context()

    def handle(self, text: str) -> BrainOutput:
        text = (text or "").strip()
        ctx = self.context
        sm = ctx.dialog
        if not text:
            return Refuse(P.REFUSE_UNKNOWN)

        classified = classify(text, ctx)
        out = None
        res = resolve(text, sm, is_command=lambda _t: classified.intent in COMMAND_INTENTS)
        if res is not None:
            out = continue_task(res, ctx)
        if out is None and sm.state == AWAITING_CHOICE and sm.pending is not None \
                and classified.intent not in COMMAND_INTENTS:
            out = AskClarification(sm.pending.question)
        if out is None:
            if sm.pending is not None:
                sm.clear_task()
            out = generate(classified, ctx)

        if hasattr(out, "text") and out.text:
            out = type(out)(text=_speakable(out.text), **(
                {"intention": out.intention} if hasattr(out, "intention") else {}))
        self._record(text, out)
        return out

    def _record(self, user_text: str, out: BrainOutput) -> None:
        ctx = self.context
        ctx.add("user", user_text)
        spoken = getattr(out, "text", None) or getattr(out, "question", None) \
            or getattr(out, "reason", None)
        if spoken:
            ctx.add("kairo", spoken)
            ctx.dialog.last_spoken = spoken


_PIPELINE = None


def handle_once(text: str) -> BrainOutput:
    return Pipeline().handle(text)


def update_device(payload) -> bool:
    """Chamado pelo Android antes de cada pedido: SIMs, acesso a notificacoes, notificacoes, VPS."""
    DEV.update(payload)
    return True


def handle_for_android(text: str, files_dir=None, device_json=None, memory_store=None) -> dict:
    global _PIPELINE
    if _PIPELINE is None:
        _PIPELINE = Pipeline()
    if memory_store is not None:
        MEM.initialize(memory_store)   # store cifrada fornecida pelo Android
    elif files_dir:
        MEM.initialize(files_dir)      # fallback sem cifra (desktop/testes)
    if device_json:
        DEV.update(device_json)
    out = _PIPELINE.handle(text)
    kind = output_kind(out)
    text_val = ""
    for attr in ("text", "question", "reason"):
        v = getattr(out, attr, None)
        if v:
            text_val = str(v)
            break
    action = ""
    params = {}
    if isinstance(out, SpeakAndAct) or hasattr(out, "intention"):
        i = out.intention
        action = i.action or ""
        params = dict(i.params or {})
    return {
        "kind": kind,
        "text": text_val,
        "action": action,
        "target": str(params.get("target", "") or ""),
        "params": json.dumps(params, ensure_ascii=False),
    }
