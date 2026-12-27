"""
KAIRO Brain - Context
Version: 1.0
Python: 3.10+

Janela de contexto em RAM (Q4).
- 8 turnos maximos (4 pares utilizador<->KAIRO).
- FIFO: ao exceder, descarta o mais antigo.
- Nao persiste entre sessoes.
"""

from dataclasses import dataclass, field
from typing import List

MAX_TURNS = 8


@dataclass
class Turn:
    role: str
    text: str


@dataclass
class Context:
    turns: List[Turn] = field(default_factory=list)
    session_active: bool = False
    locale: str = "pt-PT"

    def add(self, role: str, text: str) -> None:
        self.turns.append(Turn(role=role, text=text))
        if len(self.turns) > MAX_TURNS:
            self.turns = self.turns[-MAX_TURNS:]

    def recent(self, n: int = MAX_TURNS) -> List[Turn]:
        return self.turns[-n:]

    def clear(self) -> None:
        self.turns.clear()
        self.session_active = False
