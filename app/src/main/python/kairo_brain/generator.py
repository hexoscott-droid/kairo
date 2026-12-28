"""KAIRO Brain - Generator v2 (app)."""
from .contract import (
    BrainOutput, Speak, SpeakAndAct, AskClarification, Refuse, Intention,
)
from .classifier import (
    Classified, COMANDO_ANDROID, PERGUNTA_INFO, CONVERSA,
    PESQUISA, MEMORIA_ESCRITA, MEMORIA_LEITURA, MEMORIA_ESQUECE,
    FORA_DE_ESCOPO, CONFIRMACAO_SIM, CONFIRMACAO_NAO, NOTICIAS, AMBIGUA,
    THRESHOLD_EXECUTE, THRESHOLD_REFUSE, THRESHOLD_DIRECT,
)
from . import personality as P
from . import memory as MEM


def generate(classified: Classified, context) -> BrainOutput:
    intent = classified.intent
    conf = classified.confidence
    extracted = classified.extracted or {}
    if intent == AMBIGUA and extracted.get("clarify"):
        return AskClarification(extracted["clarify"])
    if intent == NOTICIAS:
        topic = extracted.get("topic", "").strip()
        if not topic:
            return AskClarification("Sobre qual assunto quer noticias?")
        return Speak(
            "Nao consigo consultar noticias em tempo real, Senhor. "
            "Nao tenho uma fonte de informacao actualizada disponivel."
        )
    if conf < THRESHOLD_REFUSE:
        return Refuse(P.REFUSE_UNKNOWN)
    if conf < THRESHOLD_EXECUTE:
        return AskClarification(P.CLARIFY_GENERIC)

    if intent == CONFIRMACAO_SIM:
        pending = getattr(context, "pending_intention", None)
        if pending:
            context.pending_intention = None
            return SpeakAndAct(
                text="A executar.",
                intention=Intention(
                    type="COMANDO_ANDROID",
                    action=pending.get("action", ""),
                    params={"target": pending.get("target", "")},
                    confidence=1.0,
                ),
            )
        return Speak("Nao ha nada para confirmar, Senhor.")

    if intent == CONFIRMACAO_NAO:
        if getattr(context, "pending_intention", None):
            context.pending_intention = None
            return Speak("Cancelado.")
        return Speak("Nao ha nada para cancelar, Senhor.")

    if intent == COMANDO_ANDROID:
        ext = classified.extracted or {}
        action = ext.get("action", "OPEN_APP")
        target = ext.get("target", "")
        if action in (
            "GET_TIME", "GET_DATE", "GET_BATTERY", "READ_SCREEN",
            "READ_NOTIFICATIONS", "GO_BACK", "GO_HOME", "GET_SIM_INFO",
            "GET_VOLUME", "GET_CONNECTIVITY", "LIST_ALARMS", "LIST_TIMERS",
            "LIST_CALENDAR_EVENTS", "LIST_TASKS",
        ):
            direct_params = {"target": target} if action == "LIST_CALENDAR_EVENTS" else {}
            return SpeakAndAct(
                text="",
                intention=Intention(
                    type="COMANDO_ANDROID", action=action,
                    params=direct_params, confidence=conf,
                ),
            )
        params = {"target": target}
        if action == "PREPARE_MESSAGE":
            params["message"] = ext.get("message", "")
        if action == "SET_ALARM":
            params["repeat"] = bool(ext.get("repeat", False))
        if action == "OPEN_APP":
            ack = P.ACK_OPEN_APP.format(app=target)
        elif action == "CLOSE_APP":
            ack = f"A fechar {target}."
        elif action == "CALL":
            ack = f"A ligar a {target}."
        elif action == "PREPARE_MESSAGE":
            ack = f"A preparar mensagem para {target}."
        elif action == "SET_ALARM":
            ack = f"A preparar alarme para as {target}."
        elif action == "SET_TIMER":
            ack = "A preparar temporizador."
        elif action == "OPEN_SETTINGS":
            ack = f"A abrir definicoes: {target}."
        elif action == "SET_VOLUME":
            ack = "A ajustar o volume."
        elif action.startswith("MEDIA_"):
            ack = "A controlar a musica."
        elif action == "WEB_SEARCH":
            ack = "A abrir a pesquisa no navegador."
        elif action == "CANCEL_TASK":
            ack = "A cancelar a tarefa."
        else:
            ack = P.ACK_GENERIC
        if conf < THRESHOLD_DIRECT:
            ack = P.with_address(ack)
        return SpeakAndAct(
            text=ack,
            intention=Intention(
                type="COMANDO_ANDROID", action=action,
                params=params, confidence=conf, spoken_ack=ack,
            ),
        )

    if intent == PERGUNTA_INFO:
        return Speak("Nao tenho acesso a essa informacao, Senhor.")
    if intent == CONVERSA:
        return Speak("Aqui estou, Senhor.")
    if intent == PESQUISA:
        return Speak("Pesquisa offline ainda nao disponivel, Senhor.")
    if intent == MEMORIA_ESCRITA:
        fact = (classified.extracted or {}).get("fact", "")
        if fact:
            mem = MEM.get_memory()
            if mem:
                mem.add_fact(fact)
                return Speak(P.with_address(f"Anotado: {fact}."))
        return Speak("Anotado, Senhor.")
    if intent == MEMORIA_LEITURA:
        keyword = (classified.extracted or {}).get("keyword")
        mem = MEM.get_memory()
        if not mem:
            return Speak("Nao consigo aceder a memoria, Senhor.")
        facts = mem.search_facts(keyword)
        if facts:
            return Speak(P.with_address(f"Lembro-me: {facts[-1]}."))
        return Speak("Nao me lembro de nada sobre isso, Senhor.")
    if intent == MEMORIA_ESQUECE:
        keyword = (classified.extracted or {}).get("keyword")
        mem = MEM.get_memory()
        if not mem:
            return Speak("Nao consigo aceder a memoria, Senhor.")
        clear_all = not keyword or keyword.strip().lower() == "tudo"
        n = mem.delete_facts(None if clear_all else keyword)
        if n == 0:
            return Speak("Nao tinha nada guardado sobre isso, Senhor.")
        if clear_all:
            return Speak(P.with_address(f"Esquecidos {n} factos."))
        return Speak(P.with_address(f"Esquecido: {keyword}."))
    if intent == FORA_DE_ESCOPO:
        return Refuse(P.REFUSE_OUT_OF_SCOPE)
    return AskClarification(P.CLARIFY_GENERIC)
