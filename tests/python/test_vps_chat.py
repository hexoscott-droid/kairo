"""Testes do cliente VPS (/api/chat) contra um servidor local que imita o contrato real."""
import json
import socket
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

from support import BRAIN_DIR  # noqa: F401  (torna kairo_brain importavel)
from kairo_brain import vps_chat as V

TOKEN = "token-de-teste-123"


class _Handler(BaseHTTPRequestHandler):
    # Comportamento controlado pelo teste via atributos da classe.
    mode = "ok"
    seen = []

    def log_message(self, *a):  # silencio
        pass

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(length)
        _Handler.seen.append({"auth": self.headers.get("Authorization"),
                              "body": json.loads(body or b"{}")})
        mode = _Handler.mode
        if self.path != "/api/chat":
            return self._send(404, {"error": "nao existe"})
        if mode == "401" or (self.headers.get("Authorization") != f"Bearer {TOKEN}"):
            return self._send(401, {"error": "Não autorizado."})
        if mode == "429":
            return self._send(429, {"error": "limite"})
        if mode == "502":
            return self._send(502, {"error": "motor"})
        if mode == "sleep":
            time.sleep(3)
            return self._send(200, {"reply": "tarde", "model": "gemma3:4b", "done": True})
        if mode == "html":
            self.send_response(200)
            self.send_header("Content-Type", "text/html")
            self.end_headers()
            self.wfile.write(b"<html>erro</html>")
            return
        if mode == "longo":
            longo = ("Claro. Um algoritmo e uma receita. Passo um. Passo dois. "
                     "Passo tres. Passo quatro. " + "Mais texto. " * 100)
            return self._send(200, {"reply": longo, "model": "gemma3:4b", "done": True})
        if mode == "vazio":
            return self._send(200, {"reply": "   ", "model": "gemma3:4b", "done": True})
        return self._send(200, {"reply": "Boa tarde, Senhor.", "model": "gemma3:4b", "done": True})

    def _send(self, code, obj):
        raw = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        try:
            self.wfile.write(raw)
        except BrokenPipeError:  # o cliente ja desistiu (teste de timeout)
            pass


class VpsChatTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = HTTPServer(("127.0.0.1", 0), _Handler)
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        _Handler.mode = "ok"
        _Handler.seen = []

    def msgs(self, *pairs):
        return [{"role": r, "content": c} for r, c in pairs]

    # --- sucesso e contrato
    def test_sucesso_envia_bearer_e_mensagens(self):
        r = V.chat(self.base, TOKEN, self.msgs(("user", "Bom dia")))
        self.assertEqual(r.reply, "Boa tarde, Senhor.")
        self.assertEqual(r.model, "gemma3:4b")
        self.assertEqual(_Handler.seen[-1]["auth"], f"Bearer {TOKEN}")
        self.assertEqual(_Handler.seen[-1]["body"]["messages"][-1],
                         {"role": "user", "content": "Bom dia"})

    def test_contexto_multi_turno(self):
        V.chat(self.base, TOKEN, self.msgs(("user", "Olá"), ("assistant", "Olá, Senhor."),
                                           ("user", "Explica a IA")))
        self.assertEqual(len(_Handler.seen[-1]["body"]["messages"]), 3)

    def test_corta_para_12_mensagens_mantendo_as_recentes(self):
        pairs = [("user" if i % 2 == 0 else "assistant", f"m{i}") for i in range(13)]
        pairs.append(("user", "ultima"))  # 14 no total
        V.chat(self.base, TOKEN, self.msgs(*pairs))
        sent = _Handler.seen[-1]["body"]["messages"]
        self.assertEqual(len(sent), 12)
        self.assertEqual(sent[-1]["content"], "ultima")

    def test_limita_conteudo_a_6000_caracteres(self):
        V.chat(self.base, TOKEN, self.msgs(("user", "x" * 9000)))
        self.assertEqual(len(_Handler.seen[-1]["body"]["messages"][-1]["content"]), 6000)

    # --- erros de configuracao (nao chegam ao servidor)
    def test_sem_endereco(self):
        with self.assertRaises(V.ChatError):
            V.chat("", TOKEN, self.msgs(("user", "oi")))

    def test_sem_token(self):
        with self.assertRaises(V.ChatError):
            V.chat(self.base, "", self.msgs(("user", "oi")))

    def test_http_remoto_recusado(self):
        with self.assertRaisesRegex(V.ChatError, "HTTPS"):
            V.chat("http://exemplo.org", TOKEN, self.msgs(("user", "oi")))

    def test_ultima_mensagem_tem_de_ser_do_utilizador(self):
        with self.assertRaisesRegex(V.ChatError, "ultima mensagem"):
            V.chat(self.base, TOKEN, self.msgs(("user", "a"), ("assistant", "b")))

    def test_mensagem_mal_formada(self):
        with self.assertRaises(V.ChatError):
            V.chat(self.base, TOKEN, [{"role": "system", "content": "x"}])
        with self.assertRaises(V.ChatError):
            V.chat(self.base, TOKEN, [{"role": "user", "content": 5}])

    # --- erros do servidor
    def test_token_errado_da_401_com_mensagem_pt(self):
        _Handler.mode = "401"
        with self.assertRaisesRegex(V.ChatError, "token") as cm:
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")))
        self.assertEqual(cm.exception.code, 401)
        self.assertNotIn(TOKEN, str(cm.exception))  # o token nunca aparece em erros

    def test_limite_429(self):
        _Handler.mode = "429"
        with self.assertRaisesRegex(V.ChatError, "Espere") as cm:
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")))
        self.assertEqual(cm.exception.code, 429)

    def test_motor_502(self):
        _Handler.mode = "502"
        with self.assertRaises(V.ChatError) as cm:
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")))
        self.assertEqual(cm.exception.code, 502)

    def test_resposta_html_invalida(self):
        _Handler.mode = "html"
        with self.assertRaisesRegex(V.ChatError, "invalida"):
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")))

    def test_resposta_vazia(self):
        _Handler.mode = "vazio"
        with self.assertRaisesRegex(V.ChatError, "vazia"):
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")))

    def test_tempo_esgotado(self):
        _Handler.mode = "sleep"
        t0 = time.time()
        with self.assertRaises(V.ChatError) as cm:
            V.chat(self.base, TOKEN, self.msgs(("user", "oi")), timeout=0.5)
        self.assertEqual(cm.exception.code, 504)
        self.assertLess(time.time() - t0, 2.5)

    # --- falha de rede
    def test_sem_ligacao(self):
        s = socket.socket()
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
        s.close()  # porta fechada
        with self.assertRaisesRegex(V.ChatError, "ligacao"):
            V.chat(f"http://127.0.0.1:{port}", TOKEN, self.msgs(("user", "oi")), timeout=2)


if __name__ == "__main__":
    unittest.main()


class PipelineVpsRoutingTests(unittest.TestCase):
    """Roteamento: so AMBIGUA e PESQUISA chegam a VPS; comandos locais nunca."""

    @classmethod
    def setUpClass(cls):
        cls.server = HTTPServer(("127.0.0.1", 0), _Handler)
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        from support import fresh_pipeline
        _Handler.mode = "ok"
        _Handler.seen = []
        self.p = fresh_pipeline()

    def test_comando_local_nao_vai_a_vps(self):
        out = self.p.handle("que horas sao", vps=(self.base, TOKEN))
        self.assertEqual(_Handler.seen, [])  # nenhum pedido a VPS
        self.assertEqual(out.intention.action, "GET_TIME")  # acao local, executada no telemovel

    def test_conversa_fica_local(self):
        self.p.handle("ola", vps=(self.base, TOKEN))
        self.assertEqual(_Handler.seen, [])

    def test_ambigua_vai_a_vps_com_historico(self):
        out = self.p.handle("explica-me o que e um algoritmo", vps=(self.base, TOKEN))
        self.assertEqual(out.text, "Boa tarde, Senhor.")
        sent = _Handler.seen[-1]["body"]["messages"]
        self.assertEqual(sent[-1]["role"], "user")
        self.assertTrue(sent[-1]["content"].endswith("explica-me o que e um algoritmo"))

    def test_pesquisa_geral_tem_aviso_de_modelo(self):
        out = self.p.handle("pesquisa sobre energia solar", vps=(self.base, TOKEN))
        self.assertIn("sem pesquisa na internet", out.text)
        self.assertIn("Boa tarde", out.text)

    def test_sem_servidor_mantem_comportamento_local(self):
        out = self.p.handle("explica-me o que e um algoritmo", vps=None)
        self.assertEqual(_Handler.seen, [])
        self.assertNotIn("Boa tarde", getattr(out, "text", "") or "")

    def test_erro_do_servidor_vira_fala_honesta(self):
        _Handler.mode = "502"
        out = self.p.handle("explica-me o que e um algoritmo", vps=(self.base, TOKEN))
        self.assertIn("motor de IA", out.text)


class PromptContextTests(unittest.TestCase):
    """Data/hora reais e brevidade no pedido; historico guardado sem o prefixo."""

    @classmethod
    def setUpClass(cls):
        cls.server = HTTPServer(("127.0.0.1", 0), _Handler)
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        from support import fresh_pipeline
        _Handler.mode = "ok"
        _Handler.seen = []
        self.p = fresh_pipeline()

    def test_prefixo_tem_data_hora_de_maputo_e_brevidade(self):
        from datetime import datetime, timezone
        from kairo_brain.pipeline import context_prefix
        pre = context_prefix(datetime(2026, 12, 28, 21, 21, tzinfo=timezone.utc))
        self.assertIn("23:21", pre)                    # UTC+2 (Maputo)
        self.assertIn("segunda-feira, 28 de dezembro de 2026", pre)
        self.assertIn("duas frases", pre)
        self.assertIn("noticias de hoje", pre)         # nao inventar noticias

    def test_pedido_leva_data_e_pergunta_original(self):
        self.p.handle("explica-me o que e um algoritmo", vps=(self.base, TOKEN))
        last = _Handler.seen[-1]["body"]["messages"][-1]["content"]
        self.assertIn("Data e hora atuais em Maputo", last)
        self.assertTrue(last.endswith("explica-me o que e um algoritmo"))

    def test_historico_guardado_sem_prefixo(self):
        self.p.handle("explica-me o que e um algoritmo", vps=(self.base, TOKEN))
        guardado = [t.text for t in self.p.context.recent(8) if t.role == "user"]
        self.assertEqual(guardado[-1], "explica-me o que e um algoritmo")

    def test_resposta_longa_fica_em_duas_frases(self):
        _Handler.mode = "longo"
        out = self.p.handle("explica-me o que e um algoritmo", vps=(self.base, TOKEN))
        self.assertLessEqual(len(out.text), 400 + 80)  # limite + nota de origem
        self.assertNotIn("Passo tres", out.text)

    def test_encurtar_sem_perder_frase_unica(self):
        from kairo_brain.pipeline import shorten_for_speech
        self.assertEqual(shorten_for_speech("Isso e verdade, Senhor."), "Isso e verdade, Senhor.")
        self.assertEqual(shorten_for_speech("Um. Dois. Tres."), "Um. Dois.")


class TimeClaimGuardTests(unittest.TestCase):
    """O modelo nao tem relogio: frases com uma hora inventada nao chegam a voz."""

    def test_remove_hora_inventada(self):
        from kairo_brain.pipeline import shorten_for_speech
        out = shorten_for_speech("Olá! Atualmente são 16h33. Explico a energia solar.")
        self.assertNotIn("16h33", out)
        self.assertIn("energia solar", out)

    def test_so_hora_inventada_vira_resposta_honesta(self):
        from kairo_brain.pipeline import shorten_for_speech, TIME_FALLBACK
        self.assertEqual(shorten_for_speech("Atualmente são 15:47."), TIME_FALLBACK)
