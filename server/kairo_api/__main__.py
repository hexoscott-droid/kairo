"""Run the KAIRO private API.

    python3 -m kairo_api

By default it listens only on 127.0.0.1:8080. Put an HTTPS reverse proxy in
front of it. Never expose port 11434 (Ollama) to the Internet.
"""
import logging
import os
import signal
import sys

from .config import Config
from .http import create_server
from .ollama import OllamaClient
from .rate_limit import RateLimiter
from .service import KairoService
from .store import DeviceStore


def build_service(config):
    os.makedirs(config.data_dir, exist_ok=True)
    store = DeviceStore(os.path.join(config.data_dir, "devices.json"))
    ollama = OllamaClient(config.ollama_url, config.ollama_model, config.ollama_timeout)
    limiter = RateLimiter(config.rate_limit_per_minute, 60.0)
    return KairoService(config, store, ollama, rate_limiter=limiter)


def main():
    config = Config.from_env()
    logging.basicConfig(
        level=getattr(logging, config.log_level, logging.INFO),
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    log = logging.getLogger("kairo_api")
    service = build_service(config)
    if config.host not in ("127.0.0.1", "localhost", "::1"):
        log.warning(
            "A escutar em %s. Use HTTPS num proxy inverso e nao exponha Ollama.",
            config.host,
        )
    if not config.registration_key:
        log.warning("KAIRO_REGISTRATION_KEY nao definida: o registo esta desactivado.")
    server = create_server(config.host, config.port, service, config.max_body_bytes)
    log.info(
        "KAIRO API a escutar em http://%s:%s (Ollama: %s, modelo: %s)",
        config.host,
        config.port,
        config.ollama_url,
        config.ollama_model,
    )

    def _stop(signum, frame):
        log.info("A terminar o servico (sinal %s).", signum)
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, _stop)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
