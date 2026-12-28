"""KAIRO Brain - Pipeline v3 (app).

Ordem de tratamento de cada mensagem:
  1. ContextResolver: a mensagem responde ao estado atual? (sim/nao/2/continua/...)
  2. Classificador: que pedido novo e este?
  3. Gerador: produz o BrainOutput (pode abrir uma tarefa pendente).
"""
import json
import re
from datetime import datetime, timedelta, timezone

from .contract import BrainOutput, Speak, SpeakAndAct, AskClarification, AskConfirmation, \
    NeedsPermission, Refuse, Error, output_kind
from .classifier import classify, COMMAND_INTENTS
from .context import Context
from .dialog import resolve, AWAITING_CHOICE
from .generator import generate, continue_task
from . import personality as P
from . import memory as MEM
from . import device as DEV

# Intencoes que vao ao Gemma na VPS (so quando ha servidor configurado).
# Comandos locais (hora, apps, mensagens, memoria) e CONVERSA ficam sempre no telemovel.
VPS_INTENTS = {"AMBIGUA", "PESQUISA"}
PESQUISA_NOTE = " Esta resposta vem do modelo, sem pesquisa na internet."

# Maputo usa UTC+2 todo o ano (sem horario de verao).
MAPUTO_TZ = timezone(timedelta(hours=2))
_WEEKDAYS = ["segunda-feira", "terca-feira", "quarta-feira", "quinta-feira",
             "sexta-feira", "sabado", "domingo"]
_MONTHS = ["janeiro", "fevereiro", "marco", "abril", "maio", "junho", "julho",
           "agosto", "setembro", "outubro", "novembro", "dezembro"]
SPOKEN_MAX_SENTENCES = 2
SPOKEN_MAX_CHARS = 400

_FORBIDDEN = str.maketrans({"#": " ", "*": " ", "`": " ", "\u2022": " "})


def context_prefix(now=None) -> str:
    """Data e hora atuais (Maputo) e instrucao de brevidade, para anexar a mensagem."""
    n = (now or datetime.now(MAPUTO_TZ)).astimezone(MAPUTO_TZ)
    data = f"{_WEEKDAYS[n.weekday()]}, {n.day} de {_MONTHS[n.month - 1]} de {n.year}"
    return (f"[Data e hora atuais em Maputo: {data}, {n:%H:%M}. "
            f"Nao sabes outras horas nem noticias de hoje. "
            f"Responde em no maximo duas frases.] ")


# Frases que afirmam a hora atual (o modelo nao tem relogio): removidas.
_TIME_CLAIM = re.compile(r"\b\d{1,2}\s*(?::|h)\s*\d{2}\b|\bsao\s+\d{1,2}\b|\batualmente\b.*\bhoras?\b",
                         re.IGNORECASE)
TIME_FALLBACK = "Nao tenho a hora certa neste momento, Senhor. Pergunte-me que horas sao."


def shorten_for_speech(reply: str) -> str:
    """Limita a resposta a duas frases e a 400 caracteres (leitura por voz).
    Remove frases que afirmam uma hora (a hora certa vem sempre do telemovel)."""
    text = " ".join((reply or "").split())
    parts = [p for p in re.split(r"(?<=[.!?])\s+", text) if p and not _TIME_CLAIM.search(p)]
    if not parts and text:
        return TIME_FALLBACK
    out = " ".join(parts[:SPOKEN_MAX_SENTENCES]).strip()
    if len(out) > SPOKEN_MAX_CHARS:
        out = out[:SPOKEN_MAX_CHARS].rsplit(" ", 1)[0].rstrip(",;:") + "."
    return out


def _speakable(text: str) -> str:
    return " ".join(text.translate(_FORBIDDEN).split())


class Pipeline:
    def __init__(self):
        self.context = Context()

    def handle(self, text: str, vps=None) -> BrainOutput:
        """vps: tuplo (url, token) do servidor KAIRO, ou None (so local)."""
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
        if out is None and vps and sm.pending is None and classified.intent in VPS_INTENTS:
            out = self._ask_vps(text, classified.intent, vps)
        if out is None:
            if sm.pending is not None:
                sm.clear_task()
            out = generate(classified, ctx)

        if hasattr(out, "text") and out.text:
            out = type(out)(text=_speakable(out.text), **(
                {"intention": out.intention} if hasattr(out, "intention") else {}))
        self._record(text, out)
        return out

    def _ask_vps(self, text: str, intent: str, vps, now=None) -> BrainOutput:
        from . import vps_chat
        base, token = vps
        # Contexto recente (ultimas trocas) + a mensagem atual; so papeis user/assistant.
        msgs = [{"role": "user" if t.role == "user" else "assistant", "content": t.text}
                for t in self.context.recent(8)]
        # O modelo nao tem relogio: a data e a hora atuais vao no pedido, e a resposta
        # e pedida curta. Isto NAO fica no historico guardado.
        msgs.append({"role": "user", "content": context_prefix(now) + text})
        try:
            r = vps_chat.chat(base, token, msgs)
        except vps_chat.ChatError as e:
            return Speak(str(e))
        note = PESQUISA_NOTE if intent == "PESQUISA" else ""
        return Speak(shorten_for_speech(r.reply) + note)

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


def handle_for_android(text: str, files_dir=None, device_json=None, memory_store=None,
                       vps_url=None, vps_token=None) -> dict:
    global _PIPELINE
    if _PIPELINE is None:
        _PIPELINE = Pipeline()
    if memory_store is not None:
        MEM.initialize(memory_store)   # store cifrada fornecida pelo Android
    elif files_dir:
        MEM.initialize(files_dir)      # fallback sem cifra (desktop/testes)
    if device_json:
        DEV.update(device_json)
    vps = (vps_url, vps_token) if vps_url and vps_token else None
    out = _PIPELINE.handle(text, vps=vps)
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
