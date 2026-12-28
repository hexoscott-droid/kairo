"""
KAIRO Brain - Cliente do cerebro de IA na VPS (POST /api/chat).

Contrato real da API (kairo-api, /opt/kairo-api/index.js):
  POST {base}/api/chat
  Authorization: Bearer <token>
  Content-Type: application/json
  Corpo: {"messages": [{"role": "user"|"assistant", "content": "..."}, ...]}
         1 a 12 mensagens; a ultima tem de ser "user"; content <= 6000 caracteres.
  Resposta 200: {"reply": "...", "model": "...", "done": true}
  Erros: 400 (pedido invalido), 401 (token), 429 (limite), 502 (motor), 504 (tempo).

Regras:
- O token entra como argumento. Nunca e guardado, impresso ou metido em mensagens de erro.
- Sem resposta valida, devolve ChatError com texto pronto para dizer ao utilizador.
- Nao faz streaming: a API responde de uma vez.
"""
import json
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import List, Optional

MAX_MESSAGES = 12
MAX_CONTENT = 6000
DEFAULT_TIMEOUT_S = 130  # a API corta aos 120 s; o telemovel espera um pouco mais


class ChatError(Exception):
    """Mensagem ja pronta para ser dita ao utilizador."""

    def __init__(self, message: str, code: Optional[int] = None):
        super().__init__(message)
        self.code = code


@dataclass(frozen=True)
class ChatReply:
    reply: str
    model: str


_HTTP_MESSAGES = {
    400: "O pedido nao foi aceite pelo servidor, Senhor.",
    401: "O servidor recusou a autenticacao. Verifique o token do KAIRO.",
    429: "Fiz muitos pedidos seguidos. Espere alguns minutos, Senhor.",
    502: "O motor de IA nao conseguiu responder, Senhor.",
    504: "O KAIRO demorou demasiado a responder, Senhor.",
}


def _validate(messages: List[dict]) -> List[dict]:
    if not isinstance(messages, list) or not messages:
        raise ChatError("Nao ha mensagem para enviar, Senhor.")
    if len(messages) > MAX_MESSAGES:
        messages = messages[-MAX_MESSAGES:]  # mantem o contexto mais recente
    clean = []
    for m in messages:
        if not isinstance(m, dict) or m.get("role") not in ("user", "assistant"):
            raise ChatError("Mensagem interna invalida.")
        content = m.get("content")
        if not isinstance(content, str):
            raise ChatError("Mensagem interna invalida.")
        clean.append({"role": m["role"], "content": content[:MAX_CONTENT]})
    if clean[-1]["role"] != "user":
        raise ChatError("A ultima mensagem tem de ser do utilizador.")
    return clean


def chat(base_url: str, token: str, messages: List[dict],
         timeout: float = DEFAULT_TIMEOUT_S) -> ChatReply:
    base = (base_url or "").strip().rstrip("/")
    if not base:
        raise ChatError("O servidor do KAIRO ainda nao esta configurado, Senhor.")
    if not base.startswith("https://") and not base.startswith("http://127.0.0.1") \
            and not base.startswith("http://localhost"):
        # HTTPS obrigatorio fora do proprio dispositivo/teste local.
        raise ChatError("O endereco do servidor tem de usar HTTPS.")
    if not token:
        raise ChatError("O token do servidor nao esta configurado, Senhor.")

    clean = _validate(messages)
    body = json.dumps({"messages": clean}).encode("utf-8")
    req = urllib.request.Request(
        f"{base}/api/chat", data=body, method="POST",
        headers={"Content-Type": "application/json",
                 "Authorization": f"Bearer {token}"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read(256_000)
    except urllib.error.HTTPError as e:
        raise ChatError(_HTTP_MESSAGES.get(e.code, "O servidor devolveu um erro, Senhor."),
                        code=e.code)
    except (TimeoutError,) as e:
        raise ChatError(_HTTP_MESSAGES[504], code=504)
    except urllib.error.URLError as e:
        if isinstance(getattr(e, "reason", None), TimeoutError):
            raise ChatError(_HTTP_MESSAGES[504], code=504)
        raise ChatError("Nao consegui ligar ao servidor. Verifique a ligacao a internet, Senhor.")
    except OSError:
        raise ChatError("Nao consegui ligar ao servidor. Verifique a ligacao a internet, Senhor.")

    try:
        data = json.loads(raw.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        raise ChatError("O servidor devolveu uma resposta invalida, Senhor.")
    reply = data.get("reply") if isinstance(data, dict) else None
    if not isinstance(reply, str) or not reply.strip():
        raise ChatError("O servidor devolveu uma resposta vazia, Senhor.")
    return ChatReply(reply=reply.strip(), model=str(data.get("model") or ""))
