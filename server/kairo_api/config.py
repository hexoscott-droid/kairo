"""Configuration for the KAIRO private API.

All values come from environment variables so that secrets never live in code.
"""
import os
from dataclasses import dataclass


def _env_int(name, default, minimum=1, maximum=None):
    raw = os.environ.get(name)
    if raw is None or raw.strip() == "":
        return default
    try:
        value = int(raw)
    except ValueError:
        return default
    if value < minimum:
        return default
    if maximum is not None and value > maximum:
        return maximum
    return value


def _env_float(name, default, minimum=0.1):
    raw = os.environ.get(name)
    if raw is None or raw.strip() == "":
        return default
    try:
        value = float(raw)
    except ValueError:
        return default
    return value if value >= minimum else default


@dataclass(frozen=True)
class Config:
    host: str = "127.0.0.1"
    port: int = 8080
    data_dir: str = "data"
    registration_key: str = ""
    ollama_url: str = "http://127.0.0.1:11434"
    ollama_model: str = "gemma3:4b"
    ollama_timeout: float = 90.0
    token_ttl_days: int = 30
    max_message_chars: int = 2000
    rate_limit_per_minute: int = 20
    max_body_bytes: int = 65536
    log_level: str = "INFO"

    @classmethod
    def from_env(cls) -> "Config":
        return cls(
            host=os.environ.get("KAIRO_API_HOST", "127.0.0.1").strip() or "127.0.0.1",
            port=_env_int("KAIRO_API_PORT", 8080, 1, 65535),
            data_dir=os.environ.get("KAIRO_API_DATA_DIR", "data").strip() or "data",
            registration_key=os.environ.get("KAIRO_REGISTRATION_KEY", "").strip(),
            ollama_url=os.environ.get("KAIRO_OLLAMA_URL", "http://127.0.0.1:11434").strip()
            or "http://127.0.0.1:11434",
            ollama_model=os.environ.get("KAIRO_OLLAMA_MODEL", "gemma3:4b").strip()
            or "gemma3:4b",
            ollama_timeout=_env_float("KAIRO_OLLAMA_TIMEOUT", 90.0, 1.0),
            token_ttl_days=_env_int("KAIRO_TOKEN_TTL_DAYS", 30, 1, 3650),
            max_message_chars=_env_int("KAIRO_MAX_MESSAGE_CHARS", 2000, 1, 20000),
            rate_limit_per_minute=_env_int("KAIRO_RATE_LIMIT_PER_MINUTE", 20, 1, 100000),
            max_body_bytes=_env_int("KAIRO_MAX_BODY_BYTES", 65536, 1024, 1048576),
            log_level=os.environ.get("KAIRO_LOG_LEVEL", "INFO").strip().upper() or "INFO",
        )
