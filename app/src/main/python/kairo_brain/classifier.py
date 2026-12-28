"""
KAIRO Brain - Classifier v2
Version: 2.0
Python: 3.10+

Major improvements over v1.3:
- Verb synonyms + fuzzy matching (Levenshtein <=1)
- Context references ("abre-o", "abre isso")
- GET_TIME, GET_DATE, GET_BATTERY intents
- MEMORIA_ESQUECE intent
- Confirmation sim/nao intents (for future use)
- Better confidence scoring
"""
import re
from dataclasses import dataclass
from typing import Optional

from .messaging import is_send_request, parse_message_request
from .notifications import app_key_from_text
from .text import norm

THRESHOLD_DIRECT = 0.90
THRESHOLD_EXECUTE = 0.70
THRESHOLD_REFUSE = 0.40

CONVERSA = "CONVERSA"
PERGUNTA_INFO = "PERGUNTA_INFO"
COMANDO_ANDROID = "COMANDO_ANDROID"
PESQUISA = "PESQUISA"
MEMORIA_ESCRITA = "MEMORIA_ESCRITA"
MEMORIA_LEITURA = "MEMORIA_LEITURA"
MEMORIA_ESQUECE = "MEMORIA_ESQUECE"
AMBIGUA = "AMBIGUA"
FORA_DE_ESCOPO = "FORA_DE_ESCOPO"
CONFIRMACAO_SIM = "CONFIRMACAO_SIM"
CONFIRMACAO_NAO = "CONFIRMACAO_NAO"
NOTICIAS = "NOTICIAS"
LER_NOTIFICACOES = "LER_NOTIFICACOES"
ENVIAR_MENSAGEM = "ENVIAR_MENSAGEM"

# Intencoes que iniciam um pedido novo (quebram uma pergunta pendente).
COMMAND_INTENTS = frozenset({COMANDO_ANDROID, NOTICIAS, LER_NOTIFICACOES, ENVIAR_MENSAGEM,
                             PESQUISA, MEMORIA_ESCRITA, MEMORIA_LEITURA, MEMORIA_ESQUECE})


@dataclass(frozen=True)
class Classified:
    intent: str
    confidence: float
    raw: str
    extracted: Optional[dict] = None


ABRIR_VERBOS = ("abre", "abrir", "abri", "inicia", "iniciar", "lanca", "lancar", "entra", "entrar", "abro", "abra")
FECHAR_VERBOS = ("fecha", "fechar", "sai", "sair")
LIGAR_VERBOS = ("liga", "ligar", "chama", "chamar", "telefona", "telefonar")
PESQUISA_VERBOS = ("pesquisa", "pesquisar", "procura", "procurar", "busca", "buscar")

ABRIR_FRASES = ("podes abrir", "pode abrir", "quero abrir", "queria abrir",
                "vai ao", "vai a", "vai para o", "vai para a",
                "entra no", "entra na", "entra em",
                "abre la", "abre-me", "abre me")
FECHAR_FRASES = ("podes fechar", "quero fechar", "fecha la")
LIGAR_FRASES = ("faz uma chamada", "faz chamada", "podes ligar", "quero ligar",
                "liga para", "liga a", "ligar a", "ligar para")

ARTICULOS = ("o ", "a ", "os ", "as ", "para o ", "para a ", "para ",
             "do ", "da ", "no ", "na ", "ao ", "aos ")

_REF_VERB = re.compile(r"^(abre|abrir|fecha|fechar|liga|ligar|chama|chamar)\s*[- ]?(o|a|lo|la)$")
_REF_DEMO = re.compile(r"^(abre|fecha|liga|chama)\s+(isso|aquilo|este|esta|esse|essa)$")
_TIME_RE = re.compile(r"\b(?:que horas|horas sao|que horas sao|me diz as horas)\b")
_DATE_RE = re.compile(r"\b(?:que dia|que data|data de hoje|que dia e hoje|que dia e)\b")
_BATT_RE = re.compile(r"\b(?:bateria|quanta bateria|nivel da bateria|percentagem de bateria)\b")
_WRITE_MEM_RE = re.compile(r"^(?:lembra[- ]te|guarda|memoriza|nao\s+esquecas)\s+(?:que\s+)?(.+)$")
_DELETE_MEM_RE = re.compile(r"^(?:esquece|apaga|elimina|remove)\s+(.+)$")
_READ_MEM_RES = [
    re.compile(r"^(?:lembras?[- ]te|lembraste)\s+(?:do\s+)?que\s+te\s+disse(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"),
    re.compile(r"^o\s+que\s+te\s+disse(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"),
    re.compile(r"^o\s+que\s+te\s+pedi(?:\s+(?:sobre|de|do|da|acerca\s+de)\s+(.+))?$"),
    re.compile(r"^lembras[- ]te\s+(?:de|do|da|sobre|acerca\s+de)\s+(.+)$"),
]
_INTERROGATIVE = re.compile(r"^(?:do|o|a|os|as)\s+que\b")


_NOTIF_RE = re.compile(r"\bnotificac\w*")
_NEWS_RE = re.compile(r"\bnoticias?\b")


def _news_topic(text):
    """Tema das noticias, se o pedido o indicar ('sobre X'). 'de hoje' nao e tema."""
    m = re.search(r"\bsobre\s+(.+)$", text.strip(), re.I)
    if not m:
        return None
    topic = m.group(1).strip(" ?!.")
    return topic or None


def _lev(a, b):
    if len(a) < len(b):
        a, b = b, a
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        curr = [i] + [0] * len(b)
        for j, cb in enumerate(b, 1):
            curr[j] = min(prev[j] + 1, curr[j-1] + 1, prev[j-1] + (ca != cb))
        prev = curr
    return prev[-1]


def _strip_artigos(t):
    changed = True
    while changed:
        changed = False
        for a in ARTICULOS:
            if t.startswith(a):
                t = t[len(a):].strip()
                changed = True
    return t


def _try_verbs(t, frases, verbos):
    for f in frases:
        if t.startswith(f + " ") or t == f:
            return _strip_artigos(t[len(f):].strip())
    words = t.split()
    if not words:
        return None
    first = words[0]
    for v in verbos:
        if t.startswith(v + " "):
            return _strip_artigos(t[len(v):].strip())
    if first not in ("que", "qual", "como", "onde", "quando"):
        for v in verbos:
            if _lev(first, v) <= 1:
                rest = " ".join(words[1:])
                target = _strip_artigos(rest)
                if target:
                    return target
    return None


def _ref_action(verb, target, raw):
    if verb in ("abre", "abrir"):
        return Classified(COMANDO_ANDROID, 0.90, raw, {"action": "OPEN_APP", "target": target})
    if verb in ("fecha", "fechar"):
        return Classified(COMANDO_ANDROID, 0.90, raw, {"action": "CLOSE_APP", "target": target})
    if verb in ("liga", "ligar", "chama", "chamar"):
        return Classified(COMANDO_ANDROID, 0.85, raw, {"action": "CALL", "target": target})
    return None


def classify(text, context=None):
    # sem acentos e sem pontuacao: o reconhecimento de voz devolve "são", "estás", "?"...
    t = norm(text)
    if not t:
        return Classified(AMBIGUA, 0.20, text)

    # 0. Confirmacoes simples (respostas a perguntas pendentes sao resolvidas no pipeline)
    if t in ("sim", "yes", "confirma", "confirmo", "ok", "vai", "forca"):
        return Classified(CONFIRMACAO_SIM, 0.90, text)
    if t in ("nao", "no", "cancela", "cancelar", "para", "stop"):
        return Classified(CONFIRMACAO_NAO, 0.90, text)

    # 1. Context references
    if context and getattr(context, "last_target", None):
        m = _REF_VERB.match(t)
        if m:
            r = _ref_action(m.group(1), context.last_target, text)
            if r:
                return r
        m = _REF_DEMO.match(t)
        if m:
            r = _ref_action(m.group(1), context.last_target, text)
            if r:
                return r

    # 2. Info queries (device)
    if _BATT_RE.search(t):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_BATTERY", "target": ""})
    if _TIME_RE.search(t):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_TIME", "target": ""})
    if _DATE_RE.search(t):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_DATE", "target": ""})

    # 2b. Mensagens, notificacoes e noticias (antes dos comandos genericos)
    if is_send_request(text):
        return Classified(ENVIAR_MENSAGEM, 0.95, text, parse_message_request(text))
    if _NOTIF_RE.search(norm(text)):
        app = app_key_from_text(text)
        return Classified(LER_NOTIFICACOES, 0.95, text, {"app": app or None})
    if _NEWS_RE.search(norm(text)):
        return Classified(NOTICIAS, 0.95, text, {"topic": _news_topic(text)})

    # 3. Commands
    target = _try_verbs(t, ABRIR_FRASES, ABRIR_VERBOS)
    if target:
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "OPEN_APP", "target": target})

    target = _try_verbs(t, FECHAR_FRASES, FECHAR_VERBOS)
    if target:
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "CLOSE_APP", "target": target})

    target = _try_verbs(t, LIGAR_FRASES, LIGAR_VERBOS)
    if target:
        return Classified(COMANDO_ANDROID, 0.85, text, {"action": "CALL", "target": target})

    # 4. Memory delete (before read/write)
    m = _DELETE_MEM_RE.match(t)
    if m:
        kw = m.group(1).strip()
        return Classified(MEMORIA_ESQUECE, 0.90, text, {"keyword": kw})

    # 5. Memory read
    for pat in _READ_MEM_RES:
        m = pat.match(t)
        if m:
            kw = None
            try:
                if m.group(1):
                    kw = m.group(1).strip()
            except IndexError:
                pass
            return Classified(MEMORIA_LEITURA, 0.90, text,
                              {"keyword": kw} if kw else None)

    # 6. Memory write
    m = _WRITE_MEM_RE.match(t)
    if m:
        fact = m.group(1).strip()
        if fact and not _INTERROGATIVE.match(fact):
            return Classified(MEMORIA_ESCRITA, 0.92, text, {"fact": fact})

    # 7. Pesquisa
    target = _try_verbs(t, (), PESQUISA_VERBOS)
    if target:
        return Classified(PESQUISA, 0.85, text, {"query": target})

    # 8. Chat
    if re.search(
        r"^(?:ola|oi|bom dia|boa tarde|boa noite|obrigado|obrigada|"
        r"como estas|como tas|tudo bem|hey|ei|adeus|tchau)\b", t
    ):
        return Classified(CONVERSA, 0.90, text)

    # 9. Out of scope
    if re.search(r"^(?:compra|comprar|reserva|reservar|encomenda|encomendar)", t):
        return Classified(FORA_DE_ESCOPO, 0.85, text)

    return Classified(AMBIGUA, 0.30, text)
