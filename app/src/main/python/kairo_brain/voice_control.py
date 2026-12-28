"""
KAIRO Brain - Comandos de controlo da voz (Fase 2).

Estes comandos NAO vao ao cerebro: controlam a camada de voz no telemovel.
- STOP_CONVERSATION: sair do modo de conversa continua.
- SLOWER / FASTER: velocidade da fala.
- REPEAT: repetir a ultima resposta.
- NONE: o texto segue para o cerebro normalmente.

Frases curtas e exatas apenas. "para" sozinho NAO e comando de voz: o cerebro usa-o
para parar a leitura de notificacoes, por isso passa sempre para o cerebro.
"""
import re
import unicodedata

NONE = "NONE"
STOP_CONVERSATION = "STOP_CONVERSATION"
SLOWER = "SLOWER"
FASTER = "FASTER"
REPEAT = "REPEAT"

_STOP_PHRASES = {"para de ouvir", "ate logo", "fim da conversa", "termina a conversa", "sair"}
_REPEAT_PHRASES = {"repete", "repete isso", "repete por favor", "diz outra vez",
                   "outra vez", "pode repetir"}
MAX_WORDS_FOR_SPEED = 5


def normalize(text: str) -> str:
    """Minusculas, sem acentos nem pontuacao, espacos simples."""
    t = unicodedata.normalize("NFKD", (text or "").lower())
    t = "".join(c for c in t if not unicodedata.combining(c))
    t = re.sub(r"[^a-z0-9 ]+", " ", t)
    return " ".join(t.split())


def parse(text: str) -> str:
    t = normalize(text)
    if not t:
        return NONE
    if t in _STOP_PHRASES:
        return STOP_CONVERSATION
    if t in _REPEAT_PHRASES:
        return REPEAT
    words = t.split()
    if len(words) <= MAX_WORDS_FOR_SPEED:
        if re.search(r"\bmais devagar\b|\bdevagar\b", t):
            return SLOWER
        if re.search(r"\bmais depressa\b|\bmais rapido\b", t):
            return FASTER
    return NONE
