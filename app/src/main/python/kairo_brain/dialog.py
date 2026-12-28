"""
KAIRO Brain - Estado conversacional persistente.

ConversationStateMachine guarda a tarefa pendente (intencao, parametros ja
fornecidos, pergunta pendente), a leitura em curso e os resultados de noticias.
ContextResolver interpreta respostas curtas ("sim", "2", "a mais recente",
"o outro", "continua", "cancela") de acordo com o estado atual.
"""
from dataclasses import dataclass, field
from typing import Any, Callable, Dict, List, Optional, Tuple

from .text import norm

IDLE = "IDLE"
AWAITING_SLOT = "AWAITING_SLOT"
AWAITING_CONFIRM = "AWAITING_CONFIRM"
AWAITING_CHOICE = "AWAITING_CHOICE"
READING = "READING"
NEWS_RESULTS = "NEWS_RESULTS"

YES_WORDS = {"sim", "yes", "ok", "okay", "confirma", "confirmo", "confirmar",
             "pode", "claro", "certo", "envia", "manda", "vai", "exato", "isso"}
NO_WORDS = {"nao", "no", "cancela", "cancelar", "desiste", "nope"}
CANCEL_WORDS = NO_WORDS | {"esquece", "deixa"}
CONTINUE_WORDS = {"continua", "continue", "segue", "prossegue", "seguinte", "mais"}
CONTINUE_GLOBAL = {"continua", "continue", "prossegue"}
REPEAT_WORDS = {"repete", "repetir", "repete isso", "outra vez", "diz outra vez",
                "como", "repete por favor"}
STOP_WORDS = {"para", "parar", "chega", "basta", "para", "cancela", "stop"}

_ORDINALS = {
    "1": 0, "um": 0, "uma": 0, "primeiro": 0, "primeira": 0,
    "2": 1, "dois": 1, "duas": 1, "segundo": 1, "segunda": 1,
    "3": 2, "tres": 2, "terceiro": 2, "terceira": 2,
    "4": 3, "quatro": 3, "quarto": 3, "quarta": 3,
    "5": 4, "cinco": 4, "quinto": 4, "quinta": 4,
}


@dataclass
class Pending:
    intent: str
    params: Dict[str, Any] = field(default_factory=dict)
    slot: Optional[str] = None
    question: str = ""
    kind: str = "slot"  # slot | choice | confirm
    options: List[Tuple[str, Any]] = field(default_factory=list)


@dataclass
class ConversationStateMachine:
    state: str = IDLE
    pending: Optional[Pending] = None
    last_spoken: str = ""
    reading_queue: List[str] = field(default_factory=list)
    news_items: List[Any] = field(default_factory=list)
    last_choice_index: Optional[int] = None

    def ask(self, pending: Pending) -> None:
        self.pending = pending
        self.state = {"slot": AWAITING_SLOT,
                      "choice": AWAITING_CHOICE,
                      "confirm": AWAITING_CONFIRM}[pending.kind]

    def clear_task(self) -> None:
        self.pending = None
        self.last_choice_index = None
        self.state = READING if self.reading_queue else (
            NEWS_RESULTS if self.news_items else IDLE)

    def start_reading(self, lines: List[str]) -> None:
        self.reading_queue = list(lines)
        self.state = READING if self.reading_queue else IDLE

    def next_chunk(self, n: int) -> List[str]:
        chunk = self.reading_queue[:n]
        del self.reading_queue[:n]
        if not self.reading_queue:
            self.state = IDLE
        return chunk

    def stop_reading(self) -> None:
        self.reading_queue = []
        self.state = IDLE

    def set_news(self, items: List[Any]) -> None:
        self.news_items = list(items)
        self.state = NEWS_RESULTS if items else IDLE

    def clear_news(self) -> None:
        self.news_items = []
        if self.state == NEWS_RESULTS:
            self.state = IDLE


@dataclass(frozen=True)
class Resolution:
    kind: str  # confirm_yes | confirm_no | choice | slot | cancel | continue | repeat | stop | news_pick
    value: Any = None


def _ordinal_index(t: str, n: int) -> Optional[int]:
    for tok in t.split():
        idx = _ORDINALS.get(tok)
        if idx is not None and idx < n:
            return idx
    return None


def match_option(t: str, options: List[Tuple[str, Any]], last: Optional[int]) -> Optional[int]:
    tokens = t.split()
    if options and len(options) == 2 and last is not None and any(
            w in ("outro", "outra") for w in tokens):
        return 1 - last
    idx = _ordinal_index(t, len(options))
    if idx is not None:
        return idx
    for i, (label, _value) in enumerate(options):
        nl = norm(label)
        if nl and (nl == t or nl in t or (len(t) >= 3 and t in nl)):
            return i
    return None


def st_is_idle(sm: ConversationStateMachine) -> bool:
    return sm.state not in (READING, NEWS_RESULTS)


def resolve(text: str, sm: ConversationStateMachine,
            is_command: Callable[[str], bool] = lambda _t: False) -> Optional[Resolution]:
    """Interpreta a mensagem no contexto do estado atual. None = nao e resposta ao estado."""
    t = norm(text)
    if not t:
        return None
    words = t.split()
    st = sm.state

    if t in REPEAT_WORDS and sm.pending is None and sm.last_spoken:
        return Resolution("repeat")
    if t in CONTINUE_GLOBAL and sm.pending is None and st_is_idle(sm):
        return Resolution("continue")  # sem leitura em curso: continue() explica que nao ha nada

    if st == READING:
        if t in CONTINUE_WORDS:
            return Resolution("continue")
        if t in REPEAT_WORDS:
            return Resolution("repeat")
        if t in STOP_WORDS:
            return Resolution("stop")
        return None

    if st == NEWS_RESULTS and sm.pending is None:
        if t in REPEAT_WORDS:
            return Resolution("repeat")
        idx = _ordinal_index(t, len(sm.news_items))
        if idx is not None:
            return Resolution("news_pick", idx)
        if t in CANCEL_WORDS:
            return Resolution("cancel")
        return None

    if sm.pending is None:
        return None

    if st == AWAITING_CONFIRM:
        if words[0] in YES_WORDS and len(words) <= 4:
            return Resolution("confirm_yes")
        if words[0] in NO_WORDS:
            return Resolution("confirm_no")
        return None

    if st == AWAITING_CHOICE:
        if t in CANCEL_WORDS:
            return Resolution("cancel")
        idx = match_option(t, sm.pending.options, sm.last_choice_index)
        if idx is not None:
            return Resolution("choice", idx)
        return None

    if st == AWAITING_SLOT:
        if t in CANCEL_WORDS:
            return Resolution("cancel")
        if is_command(text):
            return None
        return Resolution("slot", text.strip())

    return None
