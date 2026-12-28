"""
KAIRO Brain - Context v2
Version: 2.0

Additions over v1.0:
- last_target (for references like "abre-o")
- pending_intention (placeholder for confirmation flow)
- topic (for detecting topic changes)
"""
from dataclasses import dataclass, field
from typing import List, Optional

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
    last_target: Optional[str] = None
    pending_intention: Optional[dict] = None
    topic: Optional[str] = None
    last_alarm: Optional[str] = None
    last_action: Optional[str] = None

    def add(self, role: str, text: str) -> None:
        self.turns.append(Turn(role=role, text=text))
        if len(self.turns) > MAX_TURNS:
            self.turns = self.turns[-MAX_TURNS:]

    def recent(self, n: int = MAX_TURNS) -> List[Turn]:
        return self.turns[-n:]

    def clear(self) -> None:
        self.turns.clear()
        self.session_active = False
        self.last_target = None
        self.pending_intention = None
        self.topic = None
        self.last_alarm = None
        self.last_action = None
