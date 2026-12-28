"""
KAIRO Brain - Pesquisa de noticias atuais atraves do servidor VPS.

Contrato HTTP esperado (GET):  {base}/v1/news?q=<tema>&lang=pt
Resposta JSON: {"articles": [{"title", "source", "published_at" (ISO 8601),
                              "summary", "url"}]}
Regras:
- Sem endereco configurado, ou servidor inacessivel, devolve erro explicito.
- Noticias sem data valida sao descartadas (nao podem ser apresentadas como atuais).
- Noticias com mais de FRESH_HOURS sao apresentadas apenas como antigas, com a data.
"""
import json
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Callable, List, Optional, Tuple

FRESH_HOURS = 48
MAX_RESULTS = 5
TIMEOUT_S = 8


class NewsError(Exception):
    """Mensagem ja pronta para ser dita ao utilizador."""


@dataclass(frozen=True)
class NewsItem:
    title: str
    source: str
    published: datetime
    summary: str
    url: str


def _parse_date(value) -> Optional[datetime]:
    if not value or not isinstance(value, str):
        return None
    try:
        d = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    if d.tzinfo is None:
        d = d.replace(tzinfo=timezone.utc)
    return d


def _default_fetch(url: str, timeout: float) -> bytes:
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        return resp.read(512_000)


def fetch_news(base_url: str, topic: str, now: Optional[datetime] = None,
               fetch: Callable[[str, float], bytes] = _default_fetch) -> List[NewsItem]:
    base = (base_url or "").strip().rstrip("/")
    if not base:
        raise NewsError("A pesquisa de noticias ainda nao esta configurada: falta o endereco do servidor.")
    if not base.startswith(("https://", "http://")):
        raise NewsError("O endereco do servidor de noticias e invalido.")
    query = urllib.parse.urlencode({"q": topic, "lang": "pt"})
    url = f"{base}/v1/news?{query}"
    try:
        raw = fetch(url, TIMEOUT_S)
    except urllib.error.HTTPError as e:
        raise NewsError(f"O servidor de noticias nao respondeu corretamente (codigo {e.code}).")
    except (urllib.error.URLError, OSError):
        raise NewsError("Nao consegui ligar ao servidor de noticias. Verifique a ligacao a internet.")
    try:
        data = json.loads(raw.decode("utf-8"))
        articles = data.get("articles", data.get("items", []))
        if not isinstance(articles, list):
            raise ValueError("articles")
    except (ValueError, AttributeError, UnicodeDecodeError):
        raise NewsError("O servidor de noticias devolveu uma resposta invalida.")

    now = now or datetime.now(timezone.utc)
    items = []
    for a in articles:
        if not isinstance(a, dict):
            continue
        title = str(a.get("title") or "").strip()
        published = _parse_date(a.get("published_at"))
        if not title or published is None or published > now + timedelta(hours=1):
            continue
        src = a.get("source")
        source = str(src.get("name") if isinstance(src, dict) else (src or "")).strip() or "fonte desconhecida"
        items.append(NewsItem(title=title, source=source, published=published,
                              summary=str(a.get("summary") or "").strip(),
                              url=str(a.get("url") or "").strip()))
    items.sort(key=lambda x: x.published, reverse=True)
    return items[:MAX_RESULTS]


def split_fresh(items: List[NewsItem], now: datetime) -> Tuple[List[NewsItem], List[NewsItem]]:
    limit = now - timedelta(hours=FRESH_HOURS)
    fresh = [i for i in items if i.published >= limit]
    stale = [i for i in items if i.published < limit]
    return fresh, stale


def _age_text(item: NewsItem, now: datetime) -> str:
    days = (now - item.published).days
    if days <= 0:
        return "publicada hoje"
    if days == 1:
        return "publicada ontem"
    return f"publicada ha {days} dias"


def describe_results(topic: str, items: List[NewsItem], now: datetime) -> str:
    """Texto falado com a lista numerada. Nunca apresenta antigas como de hoje."""
    if not items:
        return f"Nao encontrei noticias recentes sobre {topic}."
    fresh, stale = split_fresh(items, now)
    chosen = fresh or stale
    if fresh:
        head = f"Encontrei {len(fresh)} noticias recentes sobre {topic}."
    else:
        head = (f"Nao encontrei noticias de hoje sobre {topic}. "
                f"A mais recente que encontrei esta {_age_text(stale[0], now)}.")
    parts = [head]
    for n, item in enumerate(chosen[:3], start=1):
        parts.append(f"{n}: {item.title}, fonte {item.source}, {_age_text(item, now)}.")
    parts.append("Diga o numero para aprofundar uma noticia.")
    return " ".join(parts)


def describe_item(item: NewsItem, now: datetime) -> str:
    body = item.summary or "Nao ha resumo disponivel."
    return f"{item.title}. {body} Fonte: {item.source}, {_age_text(item, now)}."
