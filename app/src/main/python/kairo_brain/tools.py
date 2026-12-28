"""
KAIRO Brain - Catalogo de ferramentas.

Cada ferramenta declara: identificador, parametros obrigatorios, permissao,
executor real, se requer confirmacao e estado. So ferramentas com estado
"funcional" podem ser executadas; o teste de auditoria verifica que o executor
existe (funcao Python ou ramo do ActionDispatcher Kotlin).
"""
from dataclasses import dataclass
from typing import Dict, Optional, Tuple

FUNCIONAL = "funcional"
PENDENTE = "pendente"


@dataclass(frozen=True)
class Tool:
    id: str
    description: str
    params: Tuple[str, ...]
    permission: str          # "" | permissao Android | "NOTIFICATION_LISTENER" | "INTERNET"
    executor: str            # "python:<modulo>" | "android" | ""
    confirmation: bool
    status: str
    errors: str


CATALOG: Tuple[Tool, ...] = (
    Tool("GET_TIME", "Dizer a hora atual", (), "", "android", False, FUNCIONAL,
         "Nao falha em condicoes normais."),
    Tool("GET_DATE", "Dizer a data atual", (), "", "android", False, FUNCIONAL,
         "Nao falha em condicoes normais."),
    Tool("GET_BATTERY", "Dizer o nivel de bateria", (), "", "android", False, FUNCIONAL,
         "Devolve mensagem de erro se o sensor nao responder."),
    Tool("OPEN_APP", "Abrir uma aplicacao instalada", ("target",), "", "android", False, FUNCIONAL,
         "Mensagem 'app nao encontrada' se o alvo nao resolver."),
    Tool("CALL", "Ligar para um numero, escolhendo o SIM", ("phone",),
         "android.permission.CALL_PHONE", "android", True, FUNCIONAL,
         "Sem CALL_PHONE abre o marcador com o numero e diz isso. Falha de arranque e reportada."),
    Tool("SEND_MESSAGE", "Preparar mensagem no WhatsApp ou SMS para envio pelo utilizador",
         ("channel", "phone", "text"), "", "android", True, FUNCIONAL,
         "Sem aplicacao compativel reporta erro. Nao confirma entrega."),
    Tool("READ_NOTIFICATIONS", "Ler notificacoes recentes por aplicacao", (),
         "NOTIFICATION_LISTENER", "python:notifications", False, FUNCIONAL,
         "Sem acesso a notificacoes explica como ativar nas definicoes. Nao inventa conteudo."),
    Tool("NEWS_SEARCH", "Pesquisar noticias atuais no servidor VPS", ("topic",),
         "INTERNET", "python:news", False, FUNCIONAL,
         "Sem endereco configurado, sem internet, HTTP erro ou JSON invalido: mensagem explicita."),
    Tool("MEMORY_WRITE", "Guardar um facto", ("fact",), "", "python:memory", False, FUNCIONAL,
         "Ignora factos vazios."),
    Tool("MEMORY_READ", "Consultar factos guardados", (), "", "python:memory", False, FUNCIONAL,
         "Informa quando nao ha memoria."),
    Tool("MEMORY_DELETE", "Apagar factos guardados", (), "", "python:memory", False, FUNCIONAL,
         "Informa quando nao ha factos correspondentes."),
    Tool("CLOSE_APP", "Fechar uma aplicacao", ("target",), "", "", True, PENDENTE,
         "Sem executor: o Android nao permite fechar outras apps sem acessibilidade."),
    Tool("WEB_SEARCH", "Pesquisa generica na web", ("query",), "", "", False, PENDENTE,
         "Sem executor. Apenas notícias estão disponíveis (NEWS_SEARCH)."),
)

BY_ID: Dict[str, Tool] = {t.id: t for t in CATALOG}


def get(tool_id: str) -> Optional[Tool]:
    return BY_ID.get(tool_id)


def missing_params(tool_id: str, params: dict) -> list:
    tool = BY_ID.get(tool_id)
    if tool is None:
        return ["tool"]
    return [p for p in tool.params if not str((params or {}).get(p, "")).strip()]
