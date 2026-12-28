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
import unicodedata
from dataclasses import dataclass
from typing import Optional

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

# v3 local commands. Matching uses accent-free text so voice output works.
_SCREEN_RES = [
    re.compile(r"^(?:le|ler|leia|le-me)\s+(?:o\s+)?ecra(?:\s+(?:atual|actual))?$"),
    re.compile(r"^(?:o\s+que|que)\s+(?:esta|se\s+passa)\s+(?:no|neste)\s+ecra$"),
    re.compile(r"^(?:onde\s+estou|descreve(?:-me)?\s+o\s+ecra|le-me\s+o\s+ecra)$"),
    re.compile(r"^(?:o\s+que\s+tenho\s+no\s+ecra|o\s+que\s+ves\s+no\s+ecra)$"),
]
_NOTIF_RES = [
    re.compile(r"^(?:le|ler|leia|le-me)\s+(?:as\s+)?notificacoes$"),
    re.compile(r"^(?:tenho|ha|que|quantas)\s+notificacoes(?:\s+novas)?(?:\s+tenho)?$"),
    re.compile(r"^(?:ler|mostra|mostrar)\s+(?:as\s+)?notificacoes$"),
]
_GO_BACK_RE = re.compile(r"^(?:volta|voltar|volta\s+atras|recua|recuar|botao\s+voltar)$")
_GO_HOME_RE = re.compile(
    r"^(?:(?:vai|ir|volta|voltar)\s+(?:para\s+)?(?:o\s+)?(?:inicio|home|ecra\s+principal)|"
    r"inicio|home|ecra\s+principal)$"
)
_MSG_PREP_RE = re.compile(
    r"^(?:prepara(?:r)?|prepara-me|escreve(?:r)?|envia(?:r)?|manda(?:r)?)\s+"
    r"(?:uma\s+|um\s+)?(?:mensagem|sms)\s+"
    r"(?:(?:para|ao|a|pro|pra)\s+(?:o\s+|a\s+)?)?(.+)$"
)
_CALL_PREP_RE = re.compile(
    r"^(?:prepara(?:r)?|prepara-me)\s+(?:uma\s+)?chamada\s+"
    r"(?:para|ao|a|pro|pra)\s+(?:o\s+|a\s+)?(.+)$"
)
_ALARM_RE = re.compile(
    r"^(?:cria(?:r)?|cria-me|poe(?:r)?|poe-me|define(?:r)?|define-me|marca(?:r)?|"
    r"programa(?:r)?|acorda-me|quero)\s+"
    r"(?:um\s+)?(?:alarme\s+)?(?:para\s+)?(?:as\s+)?(\d{1,2})(?:[:h](\d{1,2}))?"
    r"(?:\s+(todos\s+os\s+dias|diariamente|todos\s+dias))?$"
)
_ALARM_STANDALONE_RE = re.compile(
    r"^(?:um\s+)?alarme\s+(?:para\s+)?(?:as\s+)?(\d{1,2})(?:[:h](\d{1,2}))?"
    r"(?:\s+(todos\s+os\s+dias|diariamente|todos\s+dias))?$"
)
_ALARM_LIST_RE = re.compile(
    r"^(?:(?:que|quais)\s+(?:(?:os|as)\s+)?(?:meus\s+)?alarmes(?:\s+tenho)?|"
    r"(?:mostra(?:r)?|mostra-me|consulta(?:r)?|ver|lista(?:r)?|diz-me)\s+"
    r"(?:(?:os|as)\s+)?(?:meus\s+)?alarmes|"
    r"(?:tenho|ha)\s+alarmes|alarmes|os meus alarmes)$"
)
_ALARM_CANCEL_RE = re.compile(
    r"^(?:cancela(?:r)?|cancela-me|apaga(?:r)?|elimina(?:r)?|remove(?:r)?|"
    r"desliga(?:r)?|para(?:r)?)\s+"
    r"(?:(?:o|os|a|as)\s+)?(?:meu\s+|todos\s+os\s+)?alarme(?:s)?"
    r"(?:\s+(?:para\s+|das\s+|de\s+|as\s+)?(todos|tudo|\d{1,2}(?:[:h]\d{1,2})?))?$"
)
_ALARM_REPEAT_RE = re.compile(
    r"^(?:repete(?:r)?|repete-me|repetir)\s+"
    r"(?:(?:o|os|a|as)\s+)?(?:meu\s+)?alarme(?:s)?"
    r"(?:\s+(?:para\s+|das\s+|de\s+|as\s+)?(todos|\d{1,2}(?:[:h]\d{1,2})?))?"
    r"(?:\s+(?:todos\s+os\s+dias|diariamente|todos\s+dias))?$"
)
_ALARM_REMAINING_RES = [
    re.compile(
        r"^(?:quanto|quantos)\s+(?:tempo|minutos?)?\s*falta(?:m)?"
        r"(?:\s+para\s+(?:o\s+)?alarme"
        r"(?:\s+(?:para\s+)?(?:as\s+)?(\d{1,2}(?:[:h]\d{1,2})?))?)?$"
    ),
    re.compile(
        r"^falta(?:m)?\s+(?:muito|quanto|quantos\s+minutos?)"
        r"(?:\s+para\s+(?:o\s+)?alarme(?:\s+(\d{1,2}(?:[:h]\d{1,2}))?))?$"
    ),
    re.compile(r"^(?:quanto\s+tempo\s+)?(?:para|ate)\s+(?:o\s+)?alarme$"),
]
_FOLLOW_UP_NOW_RE = re.compile(r"^(?:e\s+)?(?:agora|entao|depois)$")

# KAIRO 2.0 local modules: timers, SIMs, system settings, multimedia and
# connectivity. All are real Android operations; nothing is simulated.
_SETTINGS_TARGETS = (
    "wifi", "wi-fi", "bluetooth", "som", "volume", "ecra", "brilho",
    "localizacao", "gps", "bateria", "acessibilidade", "notificacoes",
    "rede movel", "dados moveis", "idioma", "aplicacoes", "definicoes",
)
_SETTINGS_RE = re.compile(
    r"^(?:abre|abrir|mostra|mostrar|vai para|entra em|entra no|entra na)\s+"
    r"(?:(?:as|os|a|o)\s+)?(?:definicoes|configuracoes|settings)"
    r"(?:\s+(?:de|do|da)\s+(.+))?$"
)
_SETTINGS_SHORT_RE = re.compile(
    r"^(?:abre|abrir|mostra|mostrar|vai para|entra em|entra no|entra na)\s+"
    r"(?:(?:as|os|a|o)\s+)?((?:" + "|".join(_SETTINGS_TARGETS) + r"))$"
)
_TIMER_SET_RE = re.compile(
    r"^(?:(?:cria(?:r)?|cria-me|poe(?:r)?|poe-me|define(?:r)?|define-me|marca(?:r)?|"
    r"inicia(?:r)?|liga(?:r)?)\s+)?(?:um\s+)?temporizador\s+"
    r"(?:de\s+|para\s+)?(\d+)\s*(segundos?|s|minutos?|min|m|horas?|h)$"
)
_TIMER_LIST_RE = re.compile(
    r"^(?:(?:que|quais)\s+(?:(?:os|as)\s+)?(?:meus\s+)?temporizadores(?:\s+tenho)?|"
    r"(?:mostra(?:r)?|mostra-me|consulta(?:r)?|ver|lista(?:r)?)\s+"
    r"(?:(?:os|as)\s+)?(?:meus\s+)?temporizadores|temporizadores|os meus temporizadores)$"
)
_TIMER_CANCEL_RE = re.compile(
    r"^(?:cancela(?:r)?|cancela-me|apaga(?:r)?|elimina(?:r)?|remove(?:r)?|"
    r"desliga(?:r)?|para(?:r)?)\s+(?:(?:o|os|a|as)\s+)?(?:meu\s+)?temporizador(?:es)?"
    r"(?:\s+(?:numero\s+)?(\d+|todos|tudo))?$"
)
_SIM_INFO_RE = re.compile(
    r"^(?:(?:que|quais|quantos)\s+sim(?:s)?\s+(?:tenho|estao ativos|activos|existem)|"
    r"(?:mostra(?:r)?|mostra-me|diz-me|lista(?:r)?|ver)\s+"
    r"(?:(?:os|as)\s+)?(?:meus\s+)?sim(?:s)?(?:\s+(?:ativos|activos))?|"
    r"(?:os\s+)?meus\s+sim(?:s)?|sim ativos|sim activos|informacao dos sim|cartoes sim)$"
)
_VOLUME_GET_RE = re.compile(
    r"^(?:qual\s+e\s+o\s+volume|que\s+volume\s+esta|como\s+esta\s+o\s+volume|"
    r"mostra(?:r)?\s+o\s+volume|diz-me\s+o\s+volume)$"
)
_VOLUME_SET_RE = re.compile(
    r"^(?:(?:aumenta(?:r)?|sobe(?:r)?|subir)\s+(?:o\s+)?(?:volume|som)|"
    r"(?:baixa(?:r)?|diminui(?:r)?|desce(?:r)?)\s+(?:o\s+)?(?:volume|som)|"
    r"(?:silencia(?:r)?|silencia-te|cortar?)\s*(?:o\s+)?(?:som|volume)?|"
    r"modo\s+silencio|"
    r"(?:poe(?:r)?|define(?:r)?|mete(?:r)?)\s+(?:o\s+)?(?:volume|som)\s+(?:a|em|para)?\s*(\d{1,3}|maximo|normal|tocar|silencio)|"
    r"volume\s+(?:a|em|para)?\s*(\d{1,3}|maximo|normal|tocar|silencio)|"
    r"(?:volume\s+)?(?:no\s+)?maximo)$"
)
_MEDIA_PAUSE_RE = re.compile(
    r"^(?:pausa(?:r)?|para(?:r)?|suspende(?:r)?)\s+(?:a\s+)?(?:musica|reproducao|video|som)$"
)
_MEDIA_PLAY_RE = re.compile(
    r"^(?:continua(?:r)?|toca(?:r)?|retoma(?:r)?|inicia(?:r)?)\s+(?:a\s+)?(?:musica|reproducao|video)$"
)
_MEDIA_NEXT_RE = re.compile(
    r"^(?:(?:proxima|seguinte|outra)\s+(?:musica|faixa|cancao)|"
    r"(?:passa(?:r)?|avanca(?:r)?)\s+(?:a\s+)?(?:musica|faixa|cancao))$"
)
_MEDIA_PREVIOUS_RE = re.compile(
    r"^(?:(?:musica|faixa|cancao)\s+(?:anterior|de tras)|"
    r"(?:volta(?:r)?|retrocede(?:r)?)\s+(?:a\s+)?(?:musica|faixa|cancao))$"
)
_CONNECTIVITY_RE = re.compile(
    r"^(?:tenho\s+(?:internet|wifi|wi-fi|rede|ligacao)|"
    r"estou\s+ligado\s+a\s+(?:internet|rede)|"
    r"(?:qual\s+e\s+|como\s+esta\s+)?(?:o\s+)?(?:estado\s+da\s+)?(?:rede|ligacao|conectividade|internet)|"
    r"estado\s+da\s+(?:rede|ligacao|conectividade))$"
)
# KAIRO 3.0 local tools: calendar, browser search and app-level tasks.
_CALENDAR_RE = re.compile(
    r"^(?:(?:que|quais)\s+(?:compromissos|eventos|reunioes)(?:\s+tenho)?"
    r"(?:\s+(hoje|amanha|esta\s+semana|nesta\s+semana))?|"
    r"(?:tenho|ha)\s+(?:compromissos|eventos|reunioes)(?:\s+(hoje|amanha|esta\s+semana))?|"
    r"(?:mostra(?:r)?|mostra-me|ver|consulta(?:r)?|le(?:r)?|le-me|diz-me)\s+"
    r"(?:(?:a|as)\s+)?(?:minha\s+)?(?:agenda|compromissos|eventos)"
    r"(?:\s+(hoje|amanha|da\s+semana|esta\s+semana))?|"
    r"(?:a\s+)?minha\s+agenda(?:\s+(hoje|amanha|da\s+semana))?)$"
)
_WEB_SEARCH_RE = re.compile(
    r"^(?:pesquisa(?:r)?|procura(?:r)?|busca(?:r)?)\s+"
    r"(?:na\s+internet|no\s+google|no\s+navegador|online)\s+(.+)$"
)
_TASKS_LIST_RE = re.compile(
    r"^(?:(?:que|quais)\s+(?:tarefas|rotinas)(?:\s+tenho)?|"
    r"(?:as\s+)?minhas\s+(?:tarefas|rotinas)|tarefas|tarefas\s+em\s+curso|"
    r"(?:mostra(?:r)?|mostra-me|lista(?:r)?|ver|consulta(?:r)?)\s+"
    r"(?:(?:as\s+)?(?:minhas\s+)?(?:tarefas|rotinas)))$"
)
_TASK_CANCEL_RE = re.compile(
    r"^(?:cancela(?:r)?|para(?:r)?|abandona(?:r)?)\s+"
    r"(?:(?:a|o)\s+)?(?:minha\s+)?(?:tarefa|rotina|plano)(?:\s+em\s+curso)?$"
)
_NEWS_RE = re.compile(
    r"\b(?:noticias?|novidades|ultimas\s+noticias|o\s+que\s+ha\s+de\s+novo|"
    r"o\s+que\s+se\s+passa\s+no\s+mundo)\b"
)
_NEWS_TOPIC_RE = re.compile(r"\b(?:sobre|acerca\s+de|de|do|da)\s+(.+)$")
_APP_ALIASES = {
    "whatsapp", "whatsap", "zap", "zapzap", "watsap", "whats",
    "youtube", "yt", "tubas", "you tube", "youtub",
    "instagram", "insta", "instagran", "gram", "ig",
    "facebook", "face", "feice", "fb", "feicebook",
    "chrome", "crom", "navegador", "browser", "internet",
    "gmail", "email", "correio", "mail", "emails",
    "spotify", "spoti", "musica", "music",
    "camera", "camara", "fotografia",
    "telefone", "phone", "dialer", "marcador",
    "mensagens", "messages", "sms", "smses",
    "definicoes", "settings", "configuracoes", "config",
    "calculadora", "calculator", "calc",
    "relogio", "clock", "alarme", "despertador",
    "maps", "mapas", "google maps", "gps",
    "fotos", "photos", "galeria", "gallery",
    "play store", "playstore", "loja", "loja de apps",
}


def _normalize_command(text):
    decomposed = unicodedata.normalize("NFD", text.strip().lower())
    plain = "".join(c for c in decomposed if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", plain).strip(" ?!.,")


def _normalize_alarm_target(raw):
    if not raw:
        return ""
    m = re.match(r"^(\d{1,2})(?:[:h](\d{1,2}))?$", raw.strip())
    if not m:
        return ""
    hour = int(m.group(1))
    minute = int(m.group(2)) if m.group(2) else 0
    if 0 <= hour <= 23 and 0 <= minute <= 59:
        return "%02d:%02d" % (hour, minute)
    return ""


def _alarm_remaining_target(plain):
    for pat in _ALARM_REMAINING_RES:
        m = pat.match(plain)
        if m:
            raw = m.group(1) if m.groups() else None
            if raw:
                norm = _normalize_alarm_target(raw)
                if norm:
                    return norm
            return ""
    return None


def _split_message_body(body):
    for sep in (" a dizer ", " dizendo ", " com o texto ", ":"):
        idx = body.find(sep)
        if idx != -1:
            return body[:idx].strip(), body[idx + len(sep):].strip()
    return body.strip(), ""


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
    t = text.strip().lower()
    if not t:
        return Classified(AMBIGUA, 0.20, text)
    plain = _normalize_command(t)

    # 0. Natural confirmations and refusals (punctuation and accents ignored).
    if plain in (
        "sim", "sim por favor", "sim faz", "sim pode", "sim pode fazer",
        "sim confirmo", "pode fazer", "podes fazer", "pode", "podes",
        "esta bem", "ta bem", "esta bom", "ok", "okay", "confirmo",
        "confirma", "confirmar", "claro", "claro que sim", "com certeza",
        "faz isso", "faca isso", "faz", "forca", "vai", "isso", "isso mesmo",
        "yes",
    ):
        return Classified(CONFIRMACAO_SIM, 0.90, text)
    if plain in (
        "nao", "no", "nao quero", "nao obrigado", "nao obrigada",
        "nao faz", "nao faca", "nao pode", "nao precisa", "cancela",
        "cancelar", "cancela isso", "deixa estar", "deixa", "deixa para la",
        "para", "parar", "stop", "desiste", "desistir", "nem pensar",
    ):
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
    if _BATT_RE.search(plain):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_BATTERY", "target": ""})
    if _TIME_RE.search(plain) or re.match(
        r"^(?:consulta(?:r)?|diz-me|diz)\s+(?:as\s+)?horas$", plain
    ):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_TIME", "target": ""})
    if _DATE_RE.search(plain):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GET_DATE", "target": ""})

    # 3. Accent-free local commands (v3). Checked before app opening so that
    # "vai para o inicio" is navigation, not an attempt to open an app.
    if any(p.match(plain) for p in _SCREEN_RES):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "READ_SCREEN", "target": ""})
    if any(p.match(plain) for p in _NOTIF_RES):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "READ_NOTIFICATIONS", "target": ""})
    if _GO_BACK_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GO_BACK", "target": ""})
    if _GO_HOME_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "GO_HOME", "target": ""})

    # KAIRO 2.0 local modules. Checked before app opening so system settings
    # and media commands are never mistaken for app names.
    if _SIM_INFO_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "GET_SIM_INFO", "target": ""})
    m = _WEB_SEARCH_RE.match(plain)
    if m:
        query = m.group(1).strip()
        if query:
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "WEB_SEARCH", "target": query,
            })
    m = _CALENDAR_RE.match(plain)
    if m:
        when = ""
        for group in m.groups():
            if group:
                when = group
                break
        if "semana" in when:
            target = "semana"
        elif "hoje" in when:
            target = "hoje"
        else:
            target = "proximos"
        return Classified(COMANDO_ANDROID, 0.92, text, {
            "action": "LIST_CALENDAR_EVENTS", "target": target,
        })
    if _TASKS_LIST_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "LIST_TASKS", "target": ""})
    if _TASK_CANCEL_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "CANCEL_TASK", "target": ""})
    if _CONNECTIVITY_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "GET_CONNECTIVITY", "target": ""})
    m = _SETTINGS_RE.match(plain)
    if m:
        target = (m.group(1) or "definicoes").strip().replace("wi-fi", "wifi")
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "OPEN_SETTINGS", "target": target})
    m = _SETTINGS_SHORT_RE.match(plain)
    if m:
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "OPEN_SETTINGS", "target": m.group(1).replace("wi-fi", "wifi")})
    if _VOLUME_GET_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "GET_VOLUME", "target": ""})
    m = _VOLUME_SET_RE.match(plain)
    if m:
        raw_volume = next((g for g in m.groups() if g), "") if m.groups() else ""
        if raw_volume == "":
            if plain.startswith("aumenta") or plain.startswith("sobe") or plain.startswith("subir"):
                raw_volume = "aumentar"
            elif plain.startswith("baixa") or plain.startswith("diminui") or plain.startswith("desce"):
                raw_volume = "baixar"
            elif "silencia" in plain or "corta" in plain or "silencio" in plain:
                raw_volume = "silenciar"
            else:
                raw_volume = "maximo"
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "SET_VOLUME", "target": raw_volume})
    if _MEDIA_PAUSE_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "MEDIA_PAUSE", "target": ""})
    if _MEDIA_PLAY_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "MEDIA_PLAY", "target": ""})
    if _MEDIA_NEXT_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "MEDIA_NEXT", "target": ""})
    if _MEDIA_PREVIOUS_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "MEDIA_PREVIOUS", "target": ""})
    m = _TIMER_SET_RE.match(plain)
    if m:
        amount = int(m.group(1))
        unit = m.group(2)
        factor = 1
        if unit.startswith("min") or unit == "m":
            factor = 60
        elif unit.startswith("h"):
            factor = 3600
        seconds = amount * factor
        if seconds > 0:
            return Classified(COMANDO_ANDROID, 0.92, text, {"action": "SET_TIMER", "target": str(seconds)})
    if _TIMER_LIST_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "LIST_TIMERS", "target": ""})
    m = _TIMER_CANCEL_RE.match(plain)
    if m:
        target = m.group(1) if m.group(1) else "proximo"
        return Classified(COMANDO_ANDROID, 0.92, text, {"action": "CANCEL_TIMER", "target": target})

    m = _CALL_PREP_RE.match(plain)
    if m:
        target = _strip_artigos(m.group(1).strip())
        if target:
            return Classified(COMANDO_ANDROID, 0.90, text, {"action": "CALL", "target": target})

    m = _MSG_PREP_RE.match(plain)
    if m:
        body = m.group(1).strip()
        recipient, message = _split_message_body(body)
        recipient = _strip_artigos(recipient)
        if recipient:
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "PREPARE_MESSAGE",
                "target": recipient,
                "message": message,
            })

    m = _ALARM_RE.match(plain) or _ALARM_STANDALONE_RE.match(plain)
    if m:
        hour = int(m.group(1))
        minute = int(m.group(2)) if m.group(2) else 0
        if 0 <= hour <= 23 and 0 <= minute <= 59:
            repeat_text = m.group(3) if m.lastindex and m.lastindex >= 3 else None
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "SET_ALARM",
                "target": "%02d:%02d" % (hour, minute),
                "repeat": bool(repeat_text),
            })

    if _ALARM_LIST_RE.match(plain):
        return Classified(COMANDO_ANDROID, 0.92, text, {
            "action": "LIST_ALARMS", "target": "",
        })

    m = _ALARM_CANCEL_RE.match(plain)
    if m:
        if "todos" in plain or "tudo" in plain:
            target = "todos"
        else:
            target = _normalize_alarm_target(m.group(1)) or "proximo"
        return Classified(COMANDO_ANDROID, 0.92, text, {
            "action": "CANCEL_ALARM", "target": target,
        })

    m = _ALARM_REPEAT_RE.match(plain)
    if m:
        target = _normalize_alarm_target(m.group(1)) or "proximo"
        return Classified(COMANDO_ANDROID, 0.92, text, {
            "action": "REPEAT_ALARM", "target": target,
        })

    alarm_target = _alarm_remaining_target(plain)
    if alarm_target is not None:
        if alarm_target:
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "ALARM_REMAINING", "target": alarm_target,
            })
        ctx_alarm = getattr(context, "last_alarm", None) if context else None
        if ctx_alarm:
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "ALARM_REMAINING", "target": ctx_alarm,
            })
        return Classified(AMBIGUA, 0.30, text, {
            "clarify": "Quanto tempo falta para que alarme?",
        })

    if _FOLLOW_UP_NOW_RE.match(plain):
        ctx_alarm = getattr(context, "last_alarm", None) if context else None
        if ctx_alarm:
            return Classified(COMANDO_ANDROID, 0.90, text, {
                "action": "ALARM_REMAINING", "target": ctx_alarm,
            })
        last_action = getattr(context, "last_action", None) if context else None
        if last_action == "GET_TIME":
            return Classified(COMANDO_ANDROID, 0.90, text, {
                "action": "GET_TIME", "target": "",
            })
        return Classified(AMBIGUA, 0.30, text, {
            "clarify": "Agora? Quer saber as horas ou o tempo que falta para um alarme?",
        })

    if plain in ("alarme", "um alarme", "alarme para quando", "cria alarme",
                 "definir alarme", "definir um alarme", "marcar alarme"):
        return Classified(AMBIGUA, 0.30, text, {
            "clarify": "Para que horas quer o alarme?",
        })

    if _NEWS_RE.search(plain):
        topic = ""
        tm = _NEWS_TOPIC_RE.search(plain)
        if tm:
            topic = tm.group(1).strip()
            if topic in ("agora", "hoje", "ja"):
                topic = ""
        return Classified(NOTICIAS, 0.85, text, {"topic": topic})

    # 3. Commands
    target = _try_verbs(t, ABRIR_FRASES, ABRIR_VERBOS)
    if target:
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "OPEN_APP", "target": target})

    target = _try_verbs(t, FECHAR_FRASES, FECHAR_VERBOS)
    if target:
        return Classified(COMANDO_ANDROID, 0.95, text, {"action": "CLOSE_APP", "target": target})

    target = _try_verbs(t, LIGAR_FRASES, LIGAR_VERBOS)
    if target:
        # Opening an app must never become a phone call, even when the user
        # says "liga o WhatsApp" instead of "abre o WhatsApp".
        if _normalize_command(target) in _APP_ALIASES:
            return Classified(COMANDO_ANDROID, 0.92, text, {
                "action": "OPEN_APP", "target": target,
            })
        return Classified(COMANDO_ANDROID, 0.85, text, {"action": "CALL", "target": target})

    # 4. Memory delete (before read/write)
    m = _DELETE_MEM_RE.match(t)
    if m:
        kw = _strip_artigos(m.group(1).strip())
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
