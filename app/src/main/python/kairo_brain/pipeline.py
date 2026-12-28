"""KAIRO Brain - Pipeline v2 (app)."""
from .contract import BrainOutput, output_kind, Speak, Refuse
from .classifier import classify
from .context import Context
from .generator import generate
from . import personality as P
from . import memory as MEM


class Pipeline:
    def __init__(self):
        self.context = Context()
        self.last_intent = ""

    def handle(self, text: str) -> BrainOutput:
        text = text.strip()
        if not text:
            self.last_intent = ""
            return Refuse(P.REFUSE_UNKNOWN)
        classified = classify(text, self.context)
        self.last_intent = classified.intent
        # A new general question or conversation starts a fresh topic. The
        # previous action and alarm context must not leak into it.
        if classified.intent in ("CONVERSA", "AMBIGUA", "NOTICIAS"):
            self.context.last_alarm = None
            self.context.last_action = None
            self.context.last_target = None
        output = generate(classified, self.context)
        if hasattr(output, "text") and not P.speakable(output.text):
            output = Speak(P.REFUSE_UNKNOWN)
        if hasattr(output, "text") and output.text:
            output = type(output)(
                **{**output.__dict__, "text": P.truncate_sentences(output.text)}
            )
        if hasattr(output, "intention"):
            i = output.intention
            target = (i.params or {}).get("target", "")
            if target and i.action in ("OPEN_APP", "CLOSE_APP", "CALL", "PREPARE_MESSAGE"):
                self.context.last_target = target
            if target and i.action in ("SET_ALARM", "ALARM_REMAINING"):
                self.context.last_alarm = target
            if i.action:
                self.context.last_action = i.action
        self.context.add("user", text)
        if hasattr(output, "text") and output.text:
            self.context.add("kairo", output.text)
        return output


_PIPELINE = None


def handle_once(text: str) -> BrainOutput:
    return Pipeline().handle(text)


def handle_for_android(text: str, files_dir=None) -> dict:
    global _PIPELINE
    if _PIPELINE is None:
        _PIPELINE = Pipeline()
    if files_dir:
        MEM.initialize(files_dir)
    out = _PIPELINE.handle(text)
    kind = output_kind(out)
    text_val = ""
    for attr in ("text", "question", "reason"):
        v = getattr(out, attr, None)
        if v:
            text_val = str(v)
            break
    action = ""
    target = ""
    message = ""
    repeat = False
    if hasattr(out, "intention"):
        i = out.intention
        action = i.action or ""
        target = (i.params.get("target", "") or "") if i.params else ""
        message = (i.params.get("message", "") or "") if i.params else ""
        repeat = bool((i.params.get("repeat", False) or False) if i.params else False)
    return {
        "kind": kind,
        "text": text_val,
        "action": action,
        "target": target,
        "message": message,
        "intent": _PIPELINE.last_intent,
        "repeat": repeat,
    }
