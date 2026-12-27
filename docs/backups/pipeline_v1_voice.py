"""KAIRO Brain - Pipeline (Android bridge)."""
from .contract import BrainOutput, output_kind, Speak, Refuse
from .classifier import classify
from .context import Context
from .generator import generate
from . import personality as P


class Pipeline:
    def __init__(self):
        self.context = Context()

    def handle(self, text: str) -> BrainOutput:
        text = text.strip()
        if not text:
            return Refuse(P.REFUSE_UNKNOWN)
        classified = classify(text)
        output = generate(classified, self.context)
        if hasattr(output, "text") and not P.speakable(output.text):
            output = Speak(P.REFUSE_UNKNOWN)
        if hasattr(output, "text"):
            output = type(output)(**{**output.__dict__, "text": P.truncate_sentences(output.text)})
        self.context.add("user", text)
        if hasattr(output, "text"):
            self.context.add("kairo", output.text)
        return output


_PIPELINE = None


def handle_once(text: str) -> BrainOutput:
    return Pipeline().handle(text)


def handle_for_android(text: str) -> dict:
    global _PIPELINE
    if _PIPELINE is None:
        _PIPELINE = Pipeline()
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
    if hasattr(out, "intention"):
        i = out.intention
        action = i.action or ""
        target = (i.params.get("target", "") or "") if i.params else ""

    return {
        "kind": kind,
        "text": text_val,
        "action": action,
        "target": target,
    }
