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
        self._pairings = []
        self._commands = []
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
            pairings = data.get("pairings", []) if isinstance(data, dict) else []
            if isinstance(pairings, list):
                self._pairings = [p for p in pairings if isinstance(p, dict)]
            else:
                self._pairings = []
            commands = data.get("commands", []) if isinstance(data, dict) else []
            if isinstance(commands, list):
                self._commands = [c for c in commands if isinstance(c, dict)]
            else:
                self._commands = []
        except Exception:
            self._devices = {}
            self._pairings = []
            self._commands = []

    def _save(self):
        folder = os.path.dirname(self.path)
        if folder:
            os.makedirs(folder, exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(
                {
                    "devices": self._devices,
                    "pairings": self._pairings,
                    "commands": self._commands,
                },
                f,
                ensure_ascii=False,
                indent=2,
            )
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

    # ---------- device pairing ----------

    def create_pairing_request(self, requester_id, requester_name, target_device_id, ttl_seconds, now=None):
        """Create a one-time pairing code. Only the hash of the code is stored."""
        now = int(time.time() if now is None else now)
        code = "%06d" % secrets.randbelow(1000000)
        pairing = {
            "pairing_id": secrets.token_hex(12),
            "requester_device_id": requester_id,
            "requester_name": requester_name,
            "target_device_id": target_device_id or "",
            "approver_device_id": "",
            "approver_name": "",
            "status": "pending",
            "code_hash": _hash_token("pairing:" + code),
            "code_expires_at": now + int(ttl_seconds),
            "created_at": now,
            "approved_at": 0,
            "revoked_at": 0,
        }
        with self._lock:
            # Keep at most 20 pending requests per requester.
            pending = [
                p for p in self._pairings
                if p.get("status") == "pending"
                and p.get("requester_device_id") == requester_id
                and int(p.get("code_expires_at", 0)) > now
            ]
            if len(pending) >= 20:
                return None, None
            self._pairings.append(pairing)
            self._save()
            return dict(pairing), code

    def approve_pairing(self, code, approver_id, approver_name, now=None):
        """Approve a pending request with its one-time code. Both sides consent."""
        if not code or not isinstance(code, str):
            return None
        now = int(time.time() if now is None else now)
        digest = _hash_token("pairing:" + code)
        with self._lock:
            for pairing in self._pairings:
                if pairing.get("status") != "pending":
                    continue
                if int(pairing.get("code_expires_at", 0)) <= now:
                    pairing["status"] = "expired"
                    continue
                stored = pairing.get("code_hash", "")
                if not stored or not hmac.compare_digest(stored, digest):
                    continue
                if pairing.get("requester_device_id") == approver_id:
                    return None
                target = pairing.get("target_device_id", "")
                if target and target != approver_id:
                    return None
                pairing["status"] = "active"
                pairing["approver_device_id"] = approver_id
                pairing["approver_name"] = approver_name
                pairing["approved_at"] = now
                pairing["code_hash"] = ""
                pairing["code_expires_at"] = 0
                self._save()
                return dict(pairing)
            self._save()
        return None

    def list_pairings(self, device_id, now=None):
        now = int(time.time() if now is None else now)
        with self._lock:
            changed = False
            for p in self._pairings:
                if p.get("status") == "pending" and int(p.get("code_expires_at", 0)) <= now:
                    p["status"] = "expired"
                    changed = True
            if changed:
                self._save()
            return [
                dict(p) for p in self._pairings
                if p.get("requester_device_id") == device_id
                or p.get("approver_device_id") == device_id
            ]

    def are_paired(self, device_a, device_b, now=None):
        """True when an active pairing links the two devices."""
        if not device_a or not device_b or device_a == device_b:
            return False
        now = int(time.time() if now is None else now)
        with self._lock:
            for p in self._pairings:
                if p.get("status") != "active":
                    continue
                a = p.get("requester_device_id")
                b = p.get("approver_device_id")
                if {a, b} == {device_a, device_b}:
                    return True
        return False

    # ---------- remote tasks between paired devices ----------

    def find_command(self, task_id):
        with self._lock:
            for command in self._commands:
                if command.get("task_id") == task_id:
                    return dict(command)
        return None

    def save_command(self, command):
        with self._lock:
            for index, existing in enumerate(self._commands):
                if existing.get("task_id") == command.get("task_id"):
                    self._commands[index] = dict(command)
                    break
            else:
                self._commands.append(dict(command))
            if len(self._commands) > 500:
                self._commands = self._commands[-500:]
            self._save()
            return dict(command)

    def all_commands(self):
        with self._lock:
            return [dict(c) for c in self._commands]

    def revoke_pairing(self, pairing_id, device_id, now=None):
        now = int(time.time() if now is None else now)
        with self._lock:
            for p in self._pairings:
                if p.get("pairing_id") != pairing_id:
                    continue
                if device_id not in (
                    p.get("requester_device_id"), p.get("approver_device_id")
                ):
                    return False
                if p.get("status") == "revoked":
                    return True
                p["status"] = "revoked"
                p["revoked_at"] = now
                p["code_hash"] = ""
                p["code_expires_at"] = 0
                self._save()
                return True
        return False
