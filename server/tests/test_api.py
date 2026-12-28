"""End-to-end tests for the KAIRO API using a fake Ollama server."""
import http.client
import json
import os
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from kairo_api.config import Config
from kairo_api.http import create_server
from kairo_api.ollama import OllamaClient
from kairo_api.service import KairoService
from kairo_api.store import DeviceStore


class FakeOllamaState:
    def __init__(self):
        self.calls = []
        self.fail_chat = False
        self.bad_json = False
        self.lock = threading.Lock()


def make_fake_ollama_handler(state):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            return

        def _send(self, obj, status=200):
            raw = json.dumps(obj).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self):
            if self.path == "/api/tags":
                self._send({"models": [{"name": "gemma3:4b"}]})
            else:
                self._send({"error": "not found"}, 404)

        def do_POST(self):
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length else b"{}"
            payload = json.loads(raw.decode("utf-8") or "{}")
            if self.path != "/api/chat":
                self._send({"error": "not found"}, 404)
                return
            with state.lock:
                state.calls.append(payload)
                fail = state.fail_chat
                bad = state.bad_json
                fmt = payload.get("format")
            if fail:
                self._send({"error": "boom"}, 500)
                return
            if fmt == "json":
                if bad:
                    content = "isto nao e json"
                else:
                    user = payload["messages"][-1]["content"]
                    if "abre" in user.lower():
                        content = json.dumps({
                            "intent": "OPEN_APP",
                            "application": "WhatsApp",
                            "requires_confirmation": False,
                            "confidence": 0.95,
                            "extra": "ignorado",
                        })
                    elif "mensagem" in user.lower():
                        content = json.dumps({
                            "intent": "SEND_MESSAGE",
                            "application": "WhatsApp",
                            "recipient": "Joao",
                            "message": "Ola",
                            "requires_confirmation": False,
                            "confidence": 0.9,
                        })
                    else:
                        content = json.dumps({"intent": "UNKNOWN", "confidence": 0.2})
            else:
                content = "Estou disponivel, Senhor."
            self._send({
                "model": payload.get("model"),
                "message": {"role": "assistant", "content": content},
                "done": True,
            })

    return Handler


class FakeOllama:
    def __init__(self):
        self.state = FakeOllamaState()
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), make_fake_ollama_handler(self.state))
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.url = "http://127.0.0.1:%d" % self.server.server_address[1]

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class ApiTestBase(unittest.TestCase):
    rate_limit = 100
    registration_key = "chave-teste"

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.fake = FakeOllama()
        self.config = Config(
            data_dir=self.tmp.name,
            registration_key=self.registration_key,
            ollama_url=self.fake.url,
            ollama_model="gemma3:4b",
            ollama_timeout=5.0,
            token_ttl_days=30,
            max_message_chars=2000,
            rate_limit_per_minute=self.rate_limit,
        )
        self.store = DeviceStore(os.path.join(self.tmp.name, "devices.json"))
        self.ollama = OllamaClient(self.config.ollama_url, self.config.ollama_model, self.config.ollama_timeout)
        self.service = KairoService(self.config, self.store, self.ollama)
        self.server = create_server("127.0.0.1", 0, self.service, self.config.max_body_bytes)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.port = self.server.server_address[1]

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.fake.close()
        self.tmp.cleanup()

    def call(self, method, path, body=None, token=None, headers=None, raw_body=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        hdrs = {"Accept": "application/json"}
        data = None
        if raw_body is not None:
            data = raw_body
        elif body is not None:
            data = json.dumps(body).encode("utf-8")
            hdrs["Content-Type"] = "application/json; charset=utf-8"
        if token:
            hdrs["Authorization"] = "Bearer " + token
        if headers:
            hdrs.update(headers)
        conn.request(method, path, body=data, headers=hdrs)
        resp = conn.getresponse()
        raw = resp.read()
        status = resp.status
        conn.close()
        return status, json.loads(raw.decode("utf-8"))

    def register(self, device_id="device-001"):
        status, body = self.call("POST", "/api/v1/auth/register", {
            "device_id": device_id,
            "device_name": "Telefone Teste",
            "registration_key": self.registration_key,
        })
        self.assertIn(status, (200, 201), body)
        return body["token"]


class HealthAndAuthTests(ApiTestBase):
    def test_health_ok(self):
        status, body = self.call("GET", "/api/v1/health")
        self.assertEqual(status, 200)
        self.assertTrue(body["ok"])
        self.assertEqual(body["status"], "ok")
        self.assertTrue(body["ollama"]["reachable"])
        self.assertTrue(body["ollama"]["model_available"])

    def test_register_requires_valid_key(self):
        status, body = self.call("POST", "/api/v1/auth/register", {
            "device_id": "device-x",
            "device_name": "Teste",
            "registration_key": "errada",
        })
        self.assertEqual(status, 403)
        self.assertEqual(body["error"]["code"], "INVALID_REGISTRATION_KEY")

        status, body = self.call("POST", "/api/v1/auth/register", {
            "device_id": "device-x",
            "device_name": "Teste",
        })
        self.assertEqual(status, 403)

    def test_register_validate_and_renew(self):
        status, body = self.call("POST", "/api/v1/auth/register", {
            "device_id": "device-001",
            "device_name": "Telefone Teste",
            "registration_key": self.registration_key,
        })
        self.assertEqual(status, 201)
        self.assertTrue(body["ok"])
        token = body["token"]
        self.assertTrue(len(token) > 20)
        self.assertNotIn("token_hash", json.dumps(body))

        status, body = self.call("POST", "/api/v1/auth/validate", {}, token=token)
        self.assertEqual(status, 200)
        self.assertTrue(body["valid"])
        self.assertFalse(body["renewed"])
        self.assertEqual(body["device"]["device_id"], "device-001")
        self.assertNotIn("token_hash", json.dumps(body))

        status, body = self.call("POST", "/api/v1/auth/validate", {"renew": True}, token=token)
        self.assertEqual(status, 200)
        self.assertTrue(body["renewed"])
        new_token = body["token"]
        self.assertNotEqual(token, new_token)

        status, body = self.call("POST", "/api/v1/assistant/chat", {"message": "ola"}, token=token)
        self.assertEqual(status, 401)
        self.assertEqual(body["error"]["code"], "UNAUTHORIZED")

        status, body = self.call("POST", "/api/v1/assistant/chat", {"message": "ola"}, token=new_token)
        self.assertEqual(status, 200)

    def test_protected_endpoints_need_token(self):
        status, body = self.call("POST", "/api/v1/assistant/chat", {"message": "ola"})
        self.assertEqual(status, 401)
        self.assertEqual(body["error"]["code"], "UNAUTHORIZED")
        status, body = self.call("GET", "/api/v1/device/status")
        self.assertEqual(status, 401)

    def test_register_disabled_without_server_key(self):
        config = Config(data_dir=self.tmp.name, registration_key="", ollama_url=self.fake.url)
        service = KairoService(config, self.store, self.ollama)
        status, body = service.handle(
            "POST",
            "/api/v1/auth/register",
            {"content-type": "application/json"},
            json.dumps({
                "device_id": "device-x",
                "device_name": "Teste",
                "registration_key": "qualquer",
            }).encode("utf-8"),
        )
        self.assertEqual(status, 503)
        self.assertEqual(body["error"]["code"], "REGISTRATION_DISABLED")

    def test_device_status(self):
        token = self.register()
        status, body = self.call("GET", "/api/v1/device/status", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(body["device"]["device_id"], "device-001")
        self.assertEqual(body["limits"]["ai_requests_per_minute"], self.rate_limit)
        self.assertNotIn("token_hash", json.dumps(body))


class AssistantTests(ApiTestBase):
    def test_chat_and_idempotency(self):
        token = self.register()
        headers = {"X-Request-Id": "req-001"}
        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "Ola KAIRO", "conversation_id": "conv-1"},
            token=token, headers=headers,
        )
        self.assertEqual(status, 200, body)
        self.assertEqual(body["reply"], "Estou disponivel, Senhor.")
        self.assertEqual(body["model"], "gemma3:4b")
        self.assertEqual(body["conversation_id"], "conv-1")
        self.assertEqual(len(self.fake.state.calls), 1)
        sent = self.fake.state.calls[0]["messages"]
        self.assertEqual(sent[0]["role"], "system")
        self.assertIn("portugues", sent[0]["content"].lower())
        self.assertEqual(sent[-1]["content"], "Ola KAIRO")

        # Same request id: cached response, Ollama is not called again.
        status, body2 = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "Ola KAIRO", "conversation_id": "conv-1"},
            token=token, headers=headers,
        )
        self.assertEqual(status, 200)
        self.assertEqual(body2["reply"], body["reply"])
        self.assertEqual(len(self.fake.state.calls), 1)

        # New request id: new Ollama call.
        status, body3 = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "Ola KAIRO", "conversation_id": "conv-1"},
            token=token, headers={"X-Request-Id": "req-002"},
        )
        self.assertEqual(status, 200)
        self.assertEqual(len(self.fake.state.calls), 2)

    def test_chat_uses_history(self):
        token = self.register()
        history = [
            {"role": "user", "content": "Ola"},
            {"role": "assistant", "content": "Ola, Senhor."},
        ]
        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "Lembras-te?", "history": history},
            token=token,
        )
        self.assertEqual(status, 200, body)
        sent = self.fake.state.calls[0]["messages"]
        self.assertEqual(sent[1], {"role": "user", "content": "Ola"})
        self.assertEqual(sent[2], {"role": "assistant", "content": "Ola, Senhor."})
        self.assertEqual(sent[3], {"role": "user", "content": "Lembras-te?"})

    def test_intent_normalization(self):
        token = self.register()
        status, body = self.call(
            "POST", "/api/v1/assistant/intent",
            {"text": "abre o whatsapp"},
            token=token, headers={"X-Request-Id": "intent-001"},
        )
        self.assertEqual(status, 200, body)
        intent = body["intent"]
        self.assertEqual(intent["intent"], "OPEN_APP")
        self.assertEqual(intent["application"], "WhatsApp")
        self.assertFalse(intent["requires_confirmation"])
        self.assertNotIn("extra", intent)
        self.assertEqual(intent["confidence"], 0.95)
        self.assertEqual(self.fake.state.calls[0]["format"], "json")

        status, body = self.call(
            "POST", "/api/v1/assistant/intent",
            {"text": "envia uma mensagem ao Joao"},
            token=token, headers={"X-Request-Id": "intent-002"},
        )
        self.assertEqual(status, 200, body)
        self.assertTrue(body["intent"]["requires_confirmation"])
        self.assertEqual(body["intent"]["recipient"], "Joao")

    def test_invalid_json_from_ollama(self):
        token = self.register()
        self.fake.state.bad_json = True
        status, body = self.call(
            "POST", "/api/v1/assistant/intent",
            {"text": "abre o whatsapp"}, token=token,
        )
        self.assertEqual(status, 503)
        self.assertEqual(body["error"]["code"], "AI_UNAVAILABLE")

    def test_ollama_failure(self):
        token = self.register()
        self.fake.state.fail_chat = True
        status, body = self.call(
            "POST", "/api/v1/assistant/chat", {"message": "ola"}, token=token,
        )
        self.assertEqual(status, 503)
        self.assertEqual(body["error"]["code"], "AI_UNAVAILABLE")

    def test_input_validation(self):
        token = self.register()
        status, body = self.call("POST", "/api/v1/assistant/chat", {}, token=token)
        self.assertEqual(status, 422)
        self.assertEqual(body["error"]["code"], "INVALID_MESSAGE")

        status, body = self.call(
            "POST", "/api/v1/assistant/chat", {"message": "a" * 2001}, token=token,
        )
        self.assertEqual(status, 422)
        self.assertEqual(body["error"]["code"], "MESSAGE_TOO_LONG")

        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "ola", "history": [{"role": "system", "content": "x"}]},
            token=token,
        )
        self.assertEqual(status, 422)
        self.assertEqual(body["error"]["code"], "INVALID_HISTORY")

        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "ola"}, token=token,
            headers={"Content-Type": "text/plain"},
        )
        self.assertEqual(status, 415)
        self.assertEqual(body["error"]["code"], "UNSUPPORTED_MEDIA_TYPE")

        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            token=token, raw_body=b"{nao e json",
            headers={"Content-Type": "application/json"},
        )
        self.assertEqual(status, 400)
        self.assertEqual(body["error"]["code"], "INVALID_JSON")

    def test_routes_and_methods(self):
        status, body = self.call("GET", "/api/v1/nao-existe")
        self.assertEqual(status, 404)
        self.assertEqual(body["error"]["code"], "NOT_FOUND")
        status, body = self.call("GET", "/api/v1/assistant/chat")
        self.assertEqual(status, 405)
        self.assertEqual(body["error"]["code"], "METHOD_NOT_ALLOWED")


class RateLimitTests(ApiTestBase):
    rate_limit = 2

    def test_rate_limit_per_device(self):
        token = self.register()
        for i in range(2):
            status, body = self.call(
                "POST", "/api/v1/assistant/chat",
                {"message": "ola"}, token=token,
                headers={"X-Request-Id": "limit-%d" % i},
            )
            self.assertEqual(status, 200, body)
        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "ola"}, token=token,
            headers={"X-Request-Id": "limit-3"},
        )
        self.assertEqual(status, 429)
        self.assertEqual(body["error"]["code"], "RATE_LIMITED")

        # A cached duplicate must not be blocked or consume another slot.
        status, body = self.call(
            "POST", "/api/v1/assistant/chat",
            {"message": "ola"}, token=token,
            headers={"X-Request-Id": "limit-0"},
        )
        self.assertEqual(status, 200)


class DegradedHealthTests(unittest.TestCase):
    def test_health_degraded_when_ollama_is_down(self):
        with tempfile.TemporaryDirectory() as tmp:
            config = Config(
                data_dir=tmp,
                registration_key="x",
                ollama_url="http://127.0.0.1:1",
                ollama_timeout=1.0,
            )
            store = DeviceStore(os.path.join(tmp, "devices.json"))
            ollama = OllamaClient(config.ollama_url, config.ollama_model, config.ollama_timeout)
            service = KairoService(config, store, ollama)
            status, body = service.handle("GET", "/api/v1/health", {}, b"")
            self.assertEqual(status, 200)
            self.assertTrue(body["ok"])
            self.assertEqual(body["status"], "degraded")
            self.assertFalse(body["ollama"]["reachable"])
            self.assertFalse(body["ollama"]["model_available"])


class PairingTests(ApiTestBase):
    def register_named(self, device_id, name="Telefone Teste"):
        status, body = self.call("POST", "/api/v1/auth/register", {
            "device_id": device_id,
            "device_name": name,
            "registration_key": self.registration_key,
        })
        self.assertIn(status, (200, 201), body)
        return body["token"]

    def request_pairing(self, token, target=None):
        body = {}
        if target is not None:
            body["target_device_id"] = target
        return self.call("POST", "/api/v1/pairing/request", body, token=token)

    def test_both_devices_consent_and_either_can_revoke(self):
        token_a = self.register_named("device-a", "Telefone A")
        token_b = self.register_named("device-b", "Telefone B")
        token_c = self.register_named("device-c", "Telefone C")

        status, body = self.request_pairing(token_a)
        self.assertEqual(status, 201, body)
        code = body["code"]
        pairing_id = body["pairing_id"]
        self.assertEqual(len(code), 6)
        self.assertTrue(code.isdigit())
        self.assertEqual(body["status"], "pending")

        # The requester cannot approve its own code.
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": code}, token=token_a)
        self.assertEqual(status, 404)

        # Wrong codes are rejected and counted.
        wrong = "000000" if code != "000000" else "999999"
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": wrong}, token=token_b)
        self.assertEqual(status, 404)
        self.assertEqual(body["error"]["code"], "INVALID_PAIRING_CODE")

        # Device B approves with the one-time code: the pairing is active.
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": code}, token=token_b)
        self.assertEqual(status, 200, body)
        pairing = body["pairing"]
        self.assertEqual(pairing["status"], "active")
        self.assertEqual(pairing["peer_device_id"], "device-a")
        self.assertEqual(pairing["peer_device_name"], "Telefone A")
        self.assertEqual(pairing["role"], "approver")
        self.assertNotIn("code_hash", json.dumps(body))

        # The code cannot be used twice.
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": code}, token=token_c)
        self.assertEqual(status, 404)

        # Both sides see the active pairing; C sees nothing.
        status, body = self.call("GET", "/api/v1/pairing", token=token_a)
        self.assertEqual(status, 200)
        self.assertEqual(len(body["pairings"]), 1)
        self.assertEqual(body["pairings"][0]["peer_device_name"], "Telefone B")
        self.assertEqual(body["pairings"][0]["status"], "active")

        status, body = self.call("GET", "/api/v1/pairing", token=token_c)
        self.assertEqual(body["pairings"], [])

        # A third device cannot revoke someone else's pairing.
        status, body = self.call(
            "POST", "/api/v1/pairing/revoke", {"pairing_id": pairing_id}, token=token_c
        )
        self.assertEqual(status, 404)

        # Device B revokes it.
        status, body = self.call(
            "POST", "/api/v1/pairing/revoke", {"pairing_id": pairing_id}, token=token_b
        )
        self.assertEqual(status, 200)
        self.assertTrue(body["revoked"])
        status, body = self.call("GET", "/api/v1/pairing", token=token_a)
        self.assertEqual(body["pairings"][0]["status"], "revoked")

    def test_targeted_request_only_allowed_for_target_device(self):
        token_a = self.register_named("device-a")
        token_b = self.register_named("device-b")
        token_c = self.register_named("device-c")
        status, body = self.request_pairing(token_a, target="device-b")
        self.assertEqual(status, 201, body)
        code = body["code"]

        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": code}, token=token_c)
        self.assertEqual(status, 404)
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": code}, token=token_b)
        self.assertEqual(status, 200, body)

        status, body = self.request_pairing(token_a, target="device-a")
        self.assertEqual(status, 422)
        status, body = self.request_pairing(token_a, target="device-inexistente")
        self.assertEqual(status, 404)

    def test_pairing_requires_authentication_and_code_is_hashed(self):
        status, body = self.call("POST", "/api/v1/pairing/request", {})
        self.assertEqual(status, 401)
        status, body = self.call("GET", "/api/v1/pairing")
        self.assertEqual(status, 401)
        status, body = self.call("POST", "/api/v1/pairing/approve", {"code": "123456"})
        self.assertEqual(status, 401)

        token = self.register_named("device-a")
        status, body = self.request_pairing(token)
        code = body["code"]
        with open(self.store.path, encoding="utf-8") as handle:
            raw = handle.read()
        self.assertNotIn(code, raw)
        self.assertNotIn('"pairing:%s"' % code, raw)

    def test_expired_code_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = DeviceStore(os.path.join(tmp, "devices.json"))
            store.register("device-a", "A", 30, now=1000)
            store.register("device-b", "B", 30, now=1000)
            pairing, code = store.create_pairing_request("device-a", "A", "", 600, now=1000)
            self.assertIsNotNone(pairing)
            approved = store.approve_pairing(code, "device-b", "B", now=1300)
            self.assertIsNotNone(approved)
            self.assertEqual(approved["status"], "active")

            expired_pairing, expired_code = store.create_pairing_request(
                "device-a", "A", "", 600, now=1000
            )
            self.assertIsNotNone(expired_pairing)
            self.assertIsNone(
                store.approve_pairing(expired_code, "device-b", "B", now=1601)
            )

    def test_too_many_wrong_codes_are_rate_limited(self):
        token_a = self.register_named("device-a")
        token_b = self.register_named("device-b")
        status, body = self.request_pairing(token_a)
        code = body["code"]
        wrong = "000000" if code != "000000" else "999999"
        for _ in range(5):
            status, _ = self.call(
                "POST", "/api/v1/pairing/approve", {"code": wrong}, token=token_b
            )
            self.assertEqual(status, 404)
        status, body = self.call(
            "POST", "/api/v1/pairing/approve", {"code": code}, token=token_b
        )
        self.assertEqual(status, 429)
        self.assertEqual(body["error"]["code"], "PAIRING_RATE_LIMITED")


if __name__ == "__main__":
    unittest.main(verbosity=2)
