"""
KAIRO Brain - Pipeline
Version: 1.0
Python: 3.10+

Orquestra os 6 estagios: ingest, classify, context, generate, validate, style.
"""

from contract import BrainOutput, output_kind, Speak, Refuse
from classifier import classify
from context import Context, MAX_TURNS
from generator import generate
import personality as P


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
            output = type(output)(
                **{**output.__dict__,
                   "text": P.truncate_sentences(output.text)}
            )

        self.context.add("user", text)
        if hasattr(output, "text"):
            self.context.add("kairo", output.text)

        return output


def handle_once(text: str) -> BrainOutput:
    return Pipeline().handle(text)


if __name__ == "__main__":
    ctx = Context()
    for i in range(10):
        ctx.add("user", f"msg {i}")
    assert len(ctx.turns) == MAX_TURNS, len(ctx.turns)
    assert ctx.turns[0].text == "msg 2", ctx.turns[0].text
    print("OK: context window (8 turnos) validado")

    cases = [
        ("abre o WhatsApp", "SPEAK_AND_ACT"),
        ("fecha o YouTube", "SPEAK_AND_ACT"),
        ("liga o Joao", "SPEAK_AND_ACT"),
        ("que horas sao", "SPEAK"),
        ("ola", "SPEAK"),
        ("lembra-te que gosto de cafe", "SPEAK"),
        ("pesquisa gatos", "SPEAK"),
        ("compra-me um bilhete", "REFUSE"),
        ("", "REFUSE"),
        ("xyzabc", "REFUSE"),
    ]
    for text, expected in cases:
        out = handle_once(text)
        actual = output_kind(out)
        assert actual == expected, f"{text!r}: got {actual}, expected {expected}"
    print(f"OK: pipeline validado com {len(cases)} casos")
