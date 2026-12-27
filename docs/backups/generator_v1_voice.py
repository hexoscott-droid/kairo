"""
KAIRO Brain - Generator
Version: 1.0
Python: 3.10+

Produz BrainOutput a partir de Classified + Context.
"""

from .contract import (
    BrainOutput, Speak, SpeakAndAct, AskClarification, Refuse, Intention,
)
from .classifier import (
    Classified, COMANDO_ANDROID, PERGUNTA_INFO, CONVERSA,
    PESQUISA, MEMORIA_ESCRITA, MEMORIA_LEITURA, FORA_DE_ESCOPO,
    THRESHOLD_EXECUTE, THRESHOLD_REFUSE, THRESHOLD_DIRECT,
)
from . import personality as P


def generate(classified: Classified, context) -> BrainOutput:
    intent = classified.intent
    conf = classified.confidence

    if conf < THRESHOLD_REFUSE:
        return Refuse(P.REFUSE_UNKNOWN)

    if conf < THRESHOLD_EXECUTE:
        return AskClarification(P.CLARIFY_GENERIC)

    if intent == COMANDO_ANDROID:
        ext = classified.extracted or {}
        target = ext.get("target", "")
        action = ext.get("action", "OPEN_APP")

        if action == "OPEN_APP":
            ack = P.ACK_OPEN_APP.format(app=target)
        elif action == "CLOSE_APP":
            ack = f"A fechar {target}."
        elif action == "CALL":
            ack = f"A ligar a {target}."
        else:
            ack = P.ACK_GENERIC

        if conf < THRESHOLD_DIRECT:
            ack = P.with_address(ack)

        intention = Intention(
            type="COMANDO_ANDROID",
            action=action,
            params={"target": target},
            confidence=conf,
            spoken_ack=ack,
        )
        return SpeakAndAct(text=ack, intention=intention)

    if intent == PERGUNTA_INFO:
        return Speak("Nao tenho acesso a essa informacao, Senhor.")

    if intent == CONVERSA:
        return Speak("Aqui estou, Senhor.")

    if intent == PESQUISA:
        return Speak("Pesquisa offline ainda nao disponivel, Senhor.")

    if intent == MEMORIA_ESCRITA:
        return Speak("Anotado, Senhor.")

    if intent == MEMORIA_LEITURA:
        return Speak("Ainda nao tenho nada guardado sobre isso, Senhor.")

    if intent == FORA_DE_ESCOPO:
        return Refuse(P.REFUSE_OUT_OF_SCOPE)

    return AskClarification(P.CLARIFY_GENERIC)
