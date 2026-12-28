"""HTTP transport for the KAIRO API. Put this service behind HTTPS."""
import json
import logging
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

from .service import ApiError, error_payload

logger = logging.getLogger("kairo_api.access")


class KairoHttpServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, server_address, service, max_body_bytes=65536):
        super().__init__(server_address, KairoRequestHandler)
        self.service = service
        self.max_body_bytes = max_body_bytes


class KairoRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "KairoAPI/1.0"
    sys_version = ""

    def do_GET(self):
        self._handle()

    def do_POST(self):
        self._handle()

    def log_message(self, fmt, *args):
        # Silence the default stderr access log. We write our own safe log line.
        return

    def _read_body(self):
        body = b""
        if self.command == "POST":
            raw_length = self.headers.get("Content-Length")
            if raw_length is None:
                raise ApiError("LENGTH_REQUIRED", "Content-Length em falta.", 411)
            try:
                length = int(raw_length)
            except ValueError:
                raise ApiError("BAD_REQUEST", "Content-Length invalido.", 400)
            if length < 0:
                raise ApiError("BAD_REQUEST", "Content-Length invalido.", 400)
            if length > self.server.max_body_bytes:
                self.close_connection = True
                raise ApiError("PAYLOAD_TOO_LARGE", "Pedido demasiado grande.", 413)
            if length:
                body = self.rfile.read(length)
        return body

    def _handle(self):
        started = time.monotonic()
        path = urlsplit(self.path).path
        if self.command == "POST" and path.rstrip("/") == "/api/v1/assistant/chat/stream":
            self._handle_stream(started, path)
            return
        try:
            body = self._read_body()
            headers = {str(k).lower(): v for k, v in self.headers.items()}
            status, payload = self.server.service.handle(self.command, self.path, headers, body)
        except ApiError as exc:
            status, payload = exc.status, error_payload(exc.code, exc.message)
        except Exception:
            logger.exception("Erro inesperado no transporte HTTP")
            status, payload = 500, error_payload("INTERNAL_ERROR", "Erro interno do servidor.")

        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            if status == 413:
                self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            elapsed_ms = (time.monotonic() - started) * 1000.0
            # Never log tokens, bodies or message content.
            logger.info("%s %s -> %s (%.1f ms)", self.command, path, status, elapsed_ms)

    def _send_json(self, status, payload):
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def _handle_stream(self, started, path):
        """Server-Sent Events for POST /api/v1/assistant/chat/stream."""
        events = None
        try:
            body = self._read_body()
            headers = {str(k).lower(): v for k, v in self.headers.items()}
            _, events = self.server.service.open_chat_stream(headers, body)
        except ApiError as exc:
            self._send_json(exc.status, error_payload(exc.code, exc.message))
            return
        except Exception:
            logger.exception("Erro inesperado no streaming")
            self._send_json(500, error_payload("INTERNAL_ERROR", "Erro interno do servidor."))
            return
        try:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.send_header("X-Accel-Buffering", "no")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.close_connection = True
            for item in events:
                chunk = (
                    "event: " + item["event"] + "\n" +
                    "data: " + json.dumps(item["data"], ensure_ascii=False) + "\n\n"
                )
                self.wfile.write(chunk.encode("utf-8"))
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError):
            # Phone cancelled or lost connection: closing the generator below
            # closes the Ollama response.
            pass
        except Exception:
            logger.exception("Erro no envio do stream")
            try:
                err = "event: error\ndata: " + json.dumps(
                    error_payload("STREAM_ERROR", "Erro ao enviar a resposta.")
                ) + "\n\n"
                self.wfile.write(err.encode("utf-8"))
                self.wfile.flush()
            except Exception:
                pass
        finally:
            if events is not None:
                try:
                    events.close()
                except Exception:
                    pass
            elapsed_ms = (time.monotonic() - started) * 1000.0
            logger.info("%s %s -> 200 (%.1f ms)", self.command, path, elapsed_ms)


def create_server(host, port, service, max_body_bytes=65536):
    return KairoHttpServer((host, int(port)), service, max_body_bytes)
