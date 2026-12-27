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

    def _handle(self):
        started = time.monotonic()
        path = urlsplit(self.path).path
        try:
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


def create_server(host, port, service, max_body_bytes=65536):
    return KairoHttpServer((host, int(port)), service, max_body_bytes)
