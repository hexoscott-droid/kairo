"""Persistent device registry for the KAIRO API.

Only SHA-256 hashes of device tokens are stored. A token is returned once,
at registration or renewal time.
"""
import hashlib
import hmac
import json
import os
import secrets
import threading
import time


def _hash_token(token):
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def public_device(record):
    """Return device fields safe to send to a client or log."""
    return {
        "device_id": record.get("device_id", ""),
        "device_name": record.get("device_name", ""),
        "created_at": int(record.get("created_at", 0)),
        "last_seen": int(record.get("last_seen", 0)),
        "expires_at": int(record.get("expires_at", 0)),
    }


class DeviceStore:
    def __init__(self, path):
        self.path = path
        self._lock = threading.RLock()
        self._devices = {}
        self._load()

    def _load(self):
        if not os.path.exists(self.path):
            return
        try:
            with open(self.path, "r", encoding="utf-8") as f:
                data = json.load(f)
            devices = data.get("devices", {}) if isinstance(data, dict) else {}
            if isinstance(devices, dict):
                self._devices = {
                    k: v for k, v in devices.items() if isinstance(k, str) and isinstance(v, dict)
                }
        except Exception:
            self._devices = {}

    def _save(self):
        folder = os.path.dirname(self.path)
        if folder:
            os.makedirs(folder, exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"devices": self._devices}, f, ensure_ascii=False, indent=2)
        os.replace(tmp, self.path)

    def register(self, device_id, device_name, ttl_days, now=None):
        """Create or rotate a device token. Returns (token, record, existed)."""
        now = int(time.time() if now is None else now)
        token = secrets.token_urlsafe(32)
        expires_at = now + int(ttl_days * 86400)
        with self._lock:
            existing = self._devices.get(device_id)
            existed = existing is not None
            created_at = int(existing.get("created_at", now)) if existed else now
            record = {
                "device_id": device_id,
                "device_name": device_name,
                "token_hash": _hash_token(token),
                "created_at": created_at,
                "last_seen": now,
                "expires_at": expires_at,
            }
            self._devices[device_id] = record
            self._save()
            return token, dict(record), existed

    def authenticate(self, token, now=None):
        """Return the device record for a valid token, else None."""
        if not token or not isinstance(token, str):
            return None
        digest = _hash_token(token)
        now = int(time.time() if now is None else now)
        with self._lock:
            for record in self._devices.values():
                stored = record.get("token_hash", "")
                if stored and hmac.compare_digest(stored, digest):
                    if int(record.get("expires_at", 0)) <= now:
                        return None
                    record["last_seen"] = now
                    self._save()
                    return dict(record)
        return None

    def renew(self, token, ttl_days, now=None):
        """Issue a new token for the device and invalidate the old one."""
        now = int(time.time() if now is None else now)
        digest = _hash_token(token)
        new_token = secrets.token_urlsafe(32)
        expires_at = now + int(ttl_days * 86400)
        with self._lock:
            for device_id, record in self._devices.items():
                stored = record.get("token_hash", "")
                if stored and hmac.compare_digest(stored, digest):
                    if int(record.get("expires_at", 0)) <= now:
                        return None
                    record["token_hash"] = _hash_token(new_token)
                    record["last_seen"] = now
                    record["expires_at"] = expires_at
                    self._save()
                    return new_token, dict(record)
        return None

    def get(self, device_id):
        with self._lock:
            record = self._devices.get(device_id)
            return dict(record) if record else None

    def revoke(self, device_id):
        with self._lock:
            if device_id in self._devices:
                del self._devices[device_id]
                self._save()
                return True
            return False

    def count(self):
        with self._lock:
            return len(self._devices)
