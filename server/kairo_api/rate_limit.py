"""Simple in-memory sliding-window rate limiter per device."""
import threading
import time
from collections import deque


class RateLimiter:
    def __init__(self, limit, window_seconds=60.0):
        self.limit = max(1, int(limit))
        self.window = float(window_seconds)
        self._hits = {}
        self._lock = threading.Lock()

    def check(self, key, now=None):
        """Return (allowed, retry_after_seconds)."""
        now = time.monotonic() if now is None else now
        with self._lock:
            queue = self._hits.setdefault(key, deque())
            cutoff = now - self.window
            while queue and queue[0] <= cutoff:
                queue.popleft()
            if len(queue) >= self.limit:
                retry = int(self.window - (now - queue[0])) + 1
                return False, max(1, retry)
            queue.append(now)
            return True, 0

    def reset(self):
        with self._lock:
            self._hits.clear()
