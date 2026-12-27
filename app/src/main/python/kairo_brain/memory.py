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

_MEMORY = None
MAX_FACT_LEN = 500


class MemoryStorage:
    MAX_FACTS = 100

    def __init__(self, path):
        self.path = path
        self._facts = []
        self._load()

    def _load(self):
        if os.path.exists(self.path):
            try:
                with open(self.path, "r", encoding="utf-8") as f:
                    data = json.load(f)
                    self._facts = [str(x) for x in data.get("facts", []) if x]
            except Exception:
                self._facts = []

    def _save(self):
        try:
            with open(self.path, "w", encoding="utf-8") as f:
                json.dump({"facts": self._facts}, f, ensure_ascii=False)
        except Exception:
            pass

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


def initialize(files_dir):
    global _MEMORY
    if _MEMORY is None and files_dir:
        path = os.path.join(files_dir, "kairo_memory.json")
        _MEMORY = MemoryStorage(path)
    return _MEMORY


def get_memory():
    return _MEMORY
