"""
KAIRO Brain - Contract
Version: 1.0
Python: 3.10+

Define os 7 tipos de saida que o cerebro devolve ao resto do sistema.
O cerebro NUNCA executa acoes diretamente - apenas emite outputs
estruturados que a camada de controlo Android interpreta.
"""

from dataclasses import dataclass, field
from typing import Optional, Union


# -------------------------------------------------------------
# Intention - comando estruturado emitido para a camada Android
# -------------------------------------------------------------

@dataclass(frozen=True)
class Intention:
    """Comando estruturado que o controlador executa."""
    type: str
    action: str
    params: dict = field(default_factory=dict)
    confidence: float = 0.0
    spoken_ack: Optional[str] = None


# -------------------------------------------------------------
# Os 7 tipos de output (o contrato)
# -------------------------------------------------------------

@dataclass(frozen=True)
class Speak:
    """Resposta so falada. Sem acao."""
    text: str


@dataclass(frozen=True)
class SpeakAndAct:
    """Fala um reconhecimento e executa uma intencao."""
    text: str
    intention: Intention


@dataclass(frozen=True)
class Act:
    """Executa uma intencao em silencio (sem fala)."""
    intention: Intention


@dataclass(frozen=True)
class AskClarification:
    """Pergunta de seguimento ao utilizador."""
    question: str


@dataclass(frozen=True)
class AskConfirmation:
    """Pede confirmacao antes de uma acao real (envio, chamada)."""
    question: str


@dataclass(frozen=True)
class NeedsPermission:
    """Acao requer permissao que o utilizador ainda nao concedeu."""
    permission: str
    intention: Intention


@dataclass(frozen=True)
class Refuse:
    """Recusa educada (fora de escopo, inseguro, etc.)."""
    reason: str


@dataclass(frozen=True)
class Error:
    """Falha tecnica dentro do cerebro."""
    reason: str


# -------------------------------------------------------------
# Alias union
# -------------------------------------------------------------

BrainOutput = Union[
    Speak,
    SpeakAndAct,
    Act,
    AskClarification,
    AskConfirmation,
    NeedsPermission,
    Refuse,
    Error,
]


# -------------------------------------------------------------
# Helper - que tipo e este output?
# -------------------------------------------------------------

def output_kind(output: BrainOutput) -> str:
    """Devolve o nome legivel do tipo de output."""
    return {
        Speak: "SPEAK",
        SpeakAndAct: "SPEAK_AND_ACT",
        Act: "ACT",
        AskClarification: "ASK_CLARIFICATION",
        AskConfirmation: "ASK_CONFIRMATION",
        NeedsPermission: "NEEDS_PERMISSION",
        Refuse: "REFUSE",
        Error: "ERROR",
    }[type(output)]
