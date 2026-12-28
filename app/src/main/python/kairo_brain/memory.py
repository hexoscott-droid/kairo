"""
KAIRO Brain - Long-term memory v2
Version: 2.0

Additions over v1.0:
- delete_facts(keyword)
- list_all()
- validation (empty, length, dedup)
- clear()
"""
import json
import os

MAX_FACT_LEN = 500
_MEMORY = None


class PlainFileStore:
    """Store em ficheiro simples. Usado apenas em testes/desktop. No Android a cifra vem do Kotlin."""

    def __init__(self, path):
        self.path = path

    def load(self):
        if not os.path.exists(self.path):
            return ""
        with open(self.path, "r", encoding="utf-8") as f:
            return f.read()

    def save(self, text):
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            f.write(text)
        os.replace(tmp, self.path)


class MemoryStorage:
    """Factos do utilizador. `store` tem load() -> str e save(str); o Android fornece uma store cifrada."""
    MAX_FACTS = 100

    def __init__(self, store):
        self._store = store
        self._facts = []
        self.save_failed = False
        self._load()

    def _load(self):
        try:
            data = json.loads(self._store.load() or "{}")
            self._facts = [str(x) for x in data.get("facts", []) if x]
        except Exception:
            self._facts = []

    def _save(self):
        try:
            self._store.save(json.dumps({"facts": self._facts}, ensure_ascii=False))
            self.save_failed = False
        except Exception:
            # falha de escrita: o facto fica em memoria e o chamador pode informar o utilizador
            self.save_failed = True

    def add_fact(self, fact):
        fact = (fact or "").strip()
        if not fact:
            return False
        if len(fact) > MAX_FACT_LEN:
            fact = fact[:MAX_FACT_LEN]
        if fact in self._facts:
            return True
        if len(self._facts) >= self.MAX_FACTS:
            self._facts = self._facts[-(self.MAX_FACTS - 1):]
        self._facts.append(fact)
        self._save()
        return True

    def search_facts(self, keyword=None):
        if not keyword:
            return list(self._facts)
        kw = keyword.lower()
        return [f for f in self._facts if kw in f.lower()]

    def delete_facts(self, keyword):
        if not keyword:
            n = len(self._facts)
            self._facts = []
            self._save()
            return n
        kw = keyword.lower()
        before = len(self._facts)
        self._facts = [f for f in self._facts if kw not in f.lower()]
        deleted = before - len(self._facts)
        if deleted:
            self._save()
        return deleted

    def list_all(self):
        return list(self._facts)

    def clear(self):
        self._facts = []
        self._save()

    def count(self):
        return len(self._facts)


def initialize(store_or_dir):
    """Aceita uma store (Android, cifrada) ou um diretorio (desktop/testes)."""
    global _MEMORY
    if _MEMORY is None and store_or_dir:
        store = store_or_dir
        if isinstance(store_or_dir, str):
            store = PlainFileStore(os.path.join(store_or_dir, "kairo_memory.json"))
        _MEMORY = MemoryStorage(store)
    return _MEMORY


def reset_for_tests():
    global _MEMORY
    _MEMORY = None


def get_memory():
    return _MEMORY
