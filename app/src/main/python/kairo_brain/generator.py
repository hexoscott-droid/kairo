"""
KAIRO Brain - Generator v3.

Converte a classificacao num BrainOutput. Pedidos com dados em falta (noticias,
notificacoes, mensagens, chamadas) passam a uma tarefa pendente guardada em
ConversationStateMachine: cada resposta seguinte preenche o slot em falta,
ate a tarefa ficar completa. Acoes reais (envio, chamada) pedem confirmacao.
"""
from datetime import datetime, timezone
from typing import Optional

from .contract import (
    BrainOutput, Speak, SpeakAndAct, AskClarification, AskConfirmation, Refuse, Intention,
)
from .classifier import (
    Classified, COMANDO_ANDROID, PERGUNTA_INFO, CONVERSA, PESQUISA, MEMORIA_ESCRITA,
    MEMORIA_LEITURA, MEMORIA_ESQUECE, FORA_DE_ESCOPO, CONFIRMACAO_SIM, CONFIRMACAO_NAO,
    NOTICIAS, LER_NOTIFICACOES, ENVIAR_MENSAGEM,
    THRESHOLD_EXECUTE, THRESHOLD_REFUSE, THRESHOLD_DIRECT,
)
from .dialog import Pending, Resolution, ConversationStateMachine
from .text import norm
from . import personality as P
from . import memory as MEM
from . import device as DEV
from . import messaging as MSG
from . import notifications as NOT
from . import news as NEWS
from . import tools as TOOLS

READ_CHUNK = NOT.CHUNK
NO_NOTIFICATION_ACCESS = ("Preciso de acesso as notificacoes. Va a Definicoes, Aplicacoes, "
                          "Acesso especial, Acesso a notificacoes, e ative o KAIRO. "
                          "Depois repita o pedido, Senhor.")
ALL_WORDS = {"todas", "todos", "tudo", "todas as apps", "qualquer", "qualquer uma"}
INTENT_TYPE = "COMANDO_ANDROID"


def _now():
    return datetime.now(timezone.utc)


# ---------------------------------------------------------------- inicio de tarefas

def generate(classified: Classified, context) -> BrainOutput:
    intent = classified.intent
    conf = classified.confidence
    if conf < THRESHOLD_REFUSE:
        return Refuse(P.REFUSE_UNKNOWN)
    if conf < THRESHOLD_EXECUTE:
        return AskClarification(P.CLARIFY_GENERIC)
    ext = classified.extracted or {}

    if intent == CONFIRMACAO_SIM:
        return Speak("Nao ha nada para confirmar, Senhor.")
    if intent == CONFIRMACAO_NAO:
        return Speak("Nao ha nada para cancelar, Senhor.")

    if intent == COMANDO_ANDROID:
        action = ext.get("action", "OPEN_APP")
        target = ext.get("target", "")
        if action in ("GET_TIME", "GET_DATE", "GET_BATTERY"):
            return SpeakAndAct(text="", intention=Intention(
                type=INTENT_TYPE, action=action, params={}, confidence=conf))
        if action == "OPEN_APP":
            ack = P.ACK_OPEN_APP.format(app=target)
            if conf < THRESHOLD_DIRECT:
                ack = P.with_address(ack)
            return SpeakAndAct(text=ack, intention=Intention(
                type=INTENT_TYPE, action=action, params={"target": target},
                confidence=conf, spoken_ack=ack))
        if action == "CLOSE_APP":
            return Refuse("Ainda nao consigo fechar aplicacoes, Senhor.")
        if action == "CALL":
            return _start_task(Pending("LIGAR", MSG.parse_call_request(classified.raw)), context)
        return AskClarification(P.CLARIFY_GENERIC)

    if intent == ENVIAR_MENSAGEM:
        params = {k: v for k, v in ext.items() if v}
        return _start_task(Pending("ENVIAR_MENSAGEM", params), context)

    if intent == LER_NOTIFICACOES:
        params = {}
        if ext.get("app"):
            params["app"] = ext["app"]
        mode = NOT.parse_mode(classified.raw)
        if mode:
            params["mode"] = mode
        return _start_task(Pending("LER_NOTIFICACOES", params), context)

    if intent == NOTICIAS:
        params = {"topic": ext.get("topic")} if ext.get("topic") else {}
        return _start_task(Pending("NOTICIAS", params), context)

    if intent == PERGUNTA_INFO:
        return Speak("Nao tenho acesso a essa informacao, Senhor.")
    if intent == CONVERSA:
        return Speak("Aqui estou, Senhor.")
    if intent == PESQUISA:
        return Speak("A pesquisa geral na web ainda nao esta disponivel, Senhor. "
                     "Posso pesquisar noticias atuais.")
    if intent == MEMORIA_ESCRITA:
        fact = ext.get("fact", "")
        if fact:
            mem = MEM.get_memory()
            if mem:
                mem.add_fact(fact)
                return Speak(P.with_address(f"Anotado: {fact}."))
        return Speak("Anotado, Senhor.")
    if intent == MEMORIA_LEITURA:
        keyword = ext.get("keyword")
        mem = MEM.get_memory()
        if not mem:
            return Speak("Nao consigo aceder a memoria, Senhor.")
        facts = mem.search_facts(keyword)
        if facts:
            return Speak(P.with_address(f"Lembro-me: {facts[-1]}."))
        return Speak("Nao me lembro de nada sobre isso, Senhor.")
    if intent == MEMORIA_ESQUECE:
        keyword = ext.get("keyword")
        mem = MEM.get_memory()
        if not mem:
            return Speak("Nao consigo aceder a memoria, Senhor.")
        n = mem.delete_facts(keyword)
        if n == 0:
            return Speak("Nao tinha nada guardado sobre isso, Senhor.")
        if keyword:
            return Speak(P.with_address(f"Esquecido: {keyword}."))
        return Speak(P.with_address(f"Esquecidos {n} factos."))
    if intent == FORA_DE_ESCOPO:
        return Refuse(P.REFUSE_OUT_OF_SCOPE)
    return AskClarification(P.CLARIFY_GENERIC)


# ---------------------------------------------------------------- slots

def _missing(p: Pending):
    """Devolve (slot, pergunta, tipo, opcoes) do proximo dado em falta, ou None."""
    pr = p.params
    if p.intent == "NOTICIAS":
        if not pr.get("topic"):
            return ("topic", "Sobre qual assunto deseja noticias?", "slot", [])
    elif p.intent == "LER_NOTIFICACOES":
        if not pr.get("app"):
            return ("app", "De qual aplicacao?", "slot", [])
        if not pr.get("mode"):
            return ("mode", "Quer ouvir as mais recentes ou todas?", "choice",
                    [("as mais recentes", "recent"), ("todas", "all")])
    elif p.intent == "ENVIAR_MENSAGEM":
        if not pr.get("recipient"):
            return ("recipient", "Para que numero deseja enviar a mensagem?", "slot", [])
        if not pr.get("channel"):
            return ("channel", "Quer enviar por WhatsApp ou por SMS?", "choice",
                    [("WhatsApp", "whatsapp"), ("SMS", "sms")])
        if not pr.get("text"):
            return ("text", "Qual e a mensagem?", "slot", [])
    elif p.intent == "LIGAR":
        if not pr.get("recipient"):
            return ("recipient", "Para que numero deseja ligar?", "slot", [])
        sims = DEV.current().sims
        if pr.get("sim_index") is None:
            if len(sims) > 1:
                opts = [(_sim_label(s, i), i) for i, s in enumerate(sims)]
                return ("sim_index", "Qual SIM quer usar?", "choice", opts)
            if len(sims) == 1:
                pr["sim_index"] = sims[0]["index"]
    return None


def _sim_label(sim, i):
    extra = f" {sim['label']}" if sim.get("label") else ""
    return f"SIM {i + 1}{extra}"


def _apply_slot(p: Pending, slot: str, value: str) -> Optional[str]:
    """Guarda o valor do slot. Devolve mensagem de erro se o valor for invalido."""
    if slot == "recipient":
        n = MSG.normalize_msisdn(value)
        if not n:
            return "Esse numero nao parece valido, Senhor."
        p.params["recipient"] = n
        return None
    if slot == "app":
        v = norm(value)
        p.params["app"] = "*" if v in ALL_WORDS else (NOT.app_key_from_text(value) or value.strip(" ?!."))
        return None
    if slot == "topic":
        topic = value.strip(" ?!.")
        if not topic:
            return "Sobre qual assunto deseja noticias?"
        p.params["topic"] = topic
        return None
    if slot == "text":
        if not value.strip():
            return "Qual e a mensagem?"
        p.params["text"] = value.strip()
        return None
    p.params[slot] = value
    return None


def _start_task(p: Pending, ctx) -> BrainOutput:
    return _advance(p, ctx)


def _advance(p: Pending, ctx) -> BrainOutput:
    sm: ConversationStateMachine = ctx.dialog
    if p.intent == "LER_NOTIFICACOES" and not DEV.current().notification_access:
        # verifica a permissao antes de perguntar seja o que for
        sm.clear_task()
        return Speak(NO_NOTIFICATION_ACCESS)
    miss = _missing(p)
    if miss is not None:
        slot, question, kind, options = miss
        sm.ask(Pending(intent=p.intent, params=p.params, slot=slot, question=question,
                       kind="choice" if kind == "choice" else "slot", options=options))
        return AskClarification(question)
    return _finish(p, ctx)


def _finish(p: Pending, ctx) -> BrainOutput:
    sm: ConversationStateMachine = ctx.dialog
    pr = p.params

    if p.intent == "NOTICIAS":
        sm.clear_task()
        now = _now()
        try:
            items = NEWS.fetch_news(DEV.current().news_base_url, pr["topic"], now=now)
        except NEWS.NewsError as e:
            return Speak(str(e))
        sm.set_news(items)
        return Speak(NEWS.describe_results(pr["topic"], items, now))

    if p.intent == "LER_NOTIFICACOES":
        sm.clear_task()
        dev = DEV.current()
        if not dev.notification_access:
            return Speak(NO_NOTIFICATION_ACCESS)
        app = None if pr.get("app") in (None, "", "*") else pr["app"]
        mode = pr.get("mode", "recent")
        items = NOT.select(dev.notifications, app, mode)
        if not items:
            if app:
                return Speak(f"Nao tenho notificacoes de {app} disponiveis neste momento, Senhor.")
            return Speak("Nao tenho notificacoes disponiveis neste momento, Senhor.")
        lines = [NOT.line_for(n, with_label=not app) for n in items]
        label = items[0]["label"] if app else ""
        intro = (f"Tem {len(items)} notificacoes de {label}. " if label
                 else f"Tem {len(items)} notificacoes. ")
        first, rest = lines[:READ_CHUNK], lines[READ_CHUNK:]
        text = intro + " ".join(first)
        if rest:
            sm.start_reading(rest)
            text += " Diga continua para ouvir mais, ou para para parar."
        return Speak(text)

    if p.intent == "ENVIAR_MENSAGEM":
        ch = "WhatsApp" if pr["channel"] == "whatsapp" else "SMS"
        q = (f"Vou preparar uma mensagem por {ch} para {MSG.format_msisdn(pr['recipient'])}, "
             f"com o texto: {pr['text']}. Confirma?")
        sm.ask(Pending(intent=p.intent, params=pr, kind="confirm", question=q))
        return AskConfirmation(q)

    if p.intent == "LIGAR":
        sims = DEV.current().sims
        idx = pr.get("sim_index")
        via = ""
        if idx is not None and sims:
            pos = next((i for i, s in enumerate(sims) if s["index"] == idx), 0)
            via = f" pelo {_sim_label(sims[pos], pos)}"
        q = f"Vou ligar para {MSG.format_msisdn(pr['recipient'])}{via}. Confirma?"
        sm.ask(Pending(intent=p.intent, params=pr, kind="confirm", question=q))
        return AskConfirmation(q)

    sm.clear_task()
    return Speak(P.CLARIFY_GENERIC)


def _execute(p: Pending) -> BrainOutput:
    """Acao real, ja confirmada pelo utilizador."""
    pr = p.params
    if p.intent == "ENVIAR_MENSAGEM":
        params = {"channel": pr["channel"], "phone": pr["recipient"], "text": pr["text"]}
        if TOOLS.missing_params("SEND_MESSAGE", params):
            return Refuse("Faltam dados para enviar a mensagem, Senhor.")
        return SpeakAndAct(text="A preparar a mensagem.", intention=Intention(
            type=INTENT_TYPE, action="SEND_MESSAGE", params=params, confidence=1.0,
            spoken_ack="A preparar a mensagem."))
    if p.intent == "LIGAR":
        idx = pr.get("sim_index")
        params = {"phone": pr["recipient"], "sim_index": -1 if idx is None else int(idx)}
        return SpeakAndAct(text="A ligar.", intention=Intention(
            type=INTENT_TYPE, action="CALL", params=params, confidence=1.0,
            spoken_ack="A ligar."))
    return Speak(P.CLARIFY_GENERIC)


# ---------------------------------------------------------------- respostas a perguntas pendentes

def continue_task(res: Resolution, ctx) -> Optional[BrainOutput]:
    """Aplica uma resposta curta ao estado atual. None = nao se aplica."""
    sm: ConversationStateMachine = ctx.dialog
    k = res.kind

    if k == "repeat":
        return Speak(sm.last_spoken or "Nao ha nada para repetir, Senhor.")

    if k == "stop":
        sm.stop_reading()
        return Speak("Parei, Senhor.")

    if k == "continue":
        chunk = sm.next_chunk(READ_CHUNK)
        if not chunk:
            return Speak("Nao ha mais nada para ler, Senhor.")
        text = " ".join(chunk)
        if sm.reading_queue:
            text += " Diga continua para ouvir mais, ou para para parar."
        return Speak(text)

    if k == "news_pick":
        item = sm.news_items[res.value]
        sm.clear_news()
        return Speak(NEWS.describe_item(item, _now()))

    if k == "cancel":
        if sm.pending is not None:
            sm.clear_task()
        else:
            sm.clear_news()
        return Speak("Cancelado, Senhor.")

    p = sm.pending
    if p is None:
        return None

    if k == "confirm_no":
        sm.clear_task()
        return Speak("Cancelado, Senhor.")

    if k == "confirm_yes":
        sm.clear_task()
        return _execute(p)

    if k == "choice":
        opt_value = p.options[res.value][1]
        p.params[p.slot] = opt_value
        sm.last_choice_index = res.value
        sm.pending = None
        return _advance(p, ctx)

    if k == "slot":
        err = _apply_slot(p, p.slot, res.value)
        if err:
            sm.pending = None
            sm.ask(Pending(intent=p.intent, params=p.params, slot=p.slot,
                           question=err + " " + p.question, kind="slot"))
            return AskClarification(err + " " + p.question)
        sm.pending = None
        return _advance(p, ctx)

    return None
