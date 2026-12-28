"""Small Ollama client using only the Python standard library.

The API service is the only component that talks to Ollama. Ollama must stay
bound to 127.0.0.1 and must never be exposed to the Internet.
"""
import json
import urllib.error
import urllib.request


class OllamaError(Exception):
    """Safe error raised when Ollama cannot produce a valid answer."""


class OllamaClient:
    def __init__(self, base_url, model, timeout):
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout = float(timeout)

    def list_models(self, timeout=2.0):
        """Return model names, or None when Ollama is unreachable."""
        request = urllib.request.Request(
            self.base_url + "/api/tags",
            headers={"Accept": "application/json"},
            method="GET",
        )
        try:
            with urllib.request.urlopen(request, timeout=min(timeout, self.timeout)) as resp:
                raw = resp.read()
        except (urllib.error.URLError, TimeoutError, OSError):
            return None
        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception:
            return None
        models = data.get("models") if isinstance(data, dict) else None
        if not isinstance(models, list):
            return []
        names = []
        for item in models:
            if isinstance(item, dict) and isinstance(item.get("name"), str):
                names.append(item["name"])
        return names

    def health(self):
        names = self.list_models()
        if names is None:
            return {"reachable": False, "model": self.model, "model_available": False}
        available = self.model in names
        if not available and ":" not in self.model and (self.model + ":latest") in names:
            available = True
        return {"reachable": True, "model": self.model, "model_available": available}

    def _post(self, path, payload):
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(
            self.base_url + path,
            data=data,
            headers={"Content-Type": "application/json", "Accept": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as resp:
                raw = resp.read()
        except urllib.error.HTTPError as exc:
            raise OllamaError(f"ollama respondeu com erro http {exc.code}") from exc
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            raise OllamaError("ollama indisponivel") from exc
        try:
            result = json.loads(raw.decode("utf-8"))
        except Exception as exc:
            raise OllamaError("resposta invalida do ollama") from exc
        if not isinstance(result, dict):
            raise OllamaError("resposta invalida do ollama")
        return result

    def _chat_content(self, messages, json_mode=False):
        payload = {
            "model": self.model,
            "messages": messages,
            "stream": False,
            "options": {"temperature": 0.0 if json_mode else 0.3},
        }
        if json_mode:
            payload["format"] = "json"
        result = self._post("/api/chat", payload)
        message = result.get("message")
        content = message.get("content") if isinstance(message, dict) else None
        if not isinstance(content, str) or not content.strip():
            raise OllamaError("resposta vazia do ollama")
        return content.strip()

    def chat(self, messages):
        return self._chat_content(messages, json_mode=False)

    def chat_stream(self, messages):
        """Yield content chunks from Ollama with stream=true.

        Closing the generator closes the HTTP response, which stops Ollama
        when the phone cancels the request.
        """
        payload = {
            "model": self.model,
            "messages": messages,
            "stream": True,
            "options": {"temperature": 0.3},
        }
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(
            self.base_url + "/api/chat",
            data=data,
            headers={"Content-Type": "application/json", "Accept": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as resp:
                for raw_line in resp:
                    line = raw_line.decode("utf-8", errors="replace").strip()
                    if not line:
                        continue
                    try:
                        parsed = json.loads(line)
                    except Exception as exc:
                        raise OllamaError("resposta invalida do ollama") from exc
                    if not isinstance(parsed, dict):
                        continue
                    if parsed.get("error"):
                        raise OllamaError("ollama respondeu com erro")
                    message = parsed.get("message")
                    content = message.get("content") if isinstance(message, dict) else None
                    if isinstance(content, str) and content:
                        yield content
                    if parsed.get("done"):
                        break
        except OllamaError:
            raise
        except urllib.error.HTTPError as exc:
            raise OllamaError(f"ollama respondeu com erro http {exc.code}") from exc
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            raise OllamaError("ollama indisponivel") from exc

    def intent(self, messages):
        content = self._chat_content(messages, json_mode=True)
        text = content.strip()
        if text.startswith("```"):
            lines = [line for line in text.splitlines() if not line.strip().startswith("```")]
            text = "\n".join(lines).strip()
        try:
            parsed = json.loads(text)
        except Exception as exc:
            raise OllamaError("ollama nao devolveu json valido") from exc
        if not isinstance(parsed, dict):
            raise OllamaError("ollama nao devolveu json valido")
        return parsed
