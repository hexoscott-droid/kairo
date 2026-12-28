import json
import threading
import unittest
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer

from support import fresh_pipeline, ms, BRAIN_DIR  # noqa: F401
from kairo_brain import device
from kairo_brain.contract import Speak, SpeakAndAct, AskClarification, AskConfirmation, Refuse
from kairo_brain.pipeline import handle_for_android


def run(p, *msgs):
    return [p.handle(m) for m in msgs]


def notif(pkg, label, title, text, hours_ago=0.0):
    return {"package": pkg, "label": label, "title": title, "text": text, "time": ms(hours_ago)}


class NewsFlowTests(unittest.TestCase):
    def setUp(self):
        device.update({})
        self.server = None

    def tearDown(self):
        if self.server:
            self.server.shutdown()
            self.server.server_close()

    def serve(self, status, body):
        class H(BaseHTTPRequestHandler):
            def do_GET(self):
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(body.encode("utf-8"))

            def log_message(self, *a):
                pass
        self.server = HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        return f"http://127.0.0.1:{self.server.server_address[1]}"

    def test_example_from_spec_asks_topic_then_searches(self):
        base = self.serve(200, json.dumps({"articles": [
            {"title": "IA avança em Maputo", "source": "Jornal A",
             "published_at": (datetime.now(timezone.utc) - timedelta(hours=3)).isoformat(),
             "summary": "Resumo da noticia.", "url": "https://x"}]}))
        p = fresh_pipeline()
        device.update({"news_base_url": base})
        out = p.handle("Quais são as notícias de hoje?")
        self.assertIsInstance(out, AskClarification)
        self.assertIn("Sobre qual assunto", out.question)
        out = p.handle("Programação.")
        self.assertIsInstance(out, Speak)
        self.assertIn("programação", out.text.lower())
        self.assertIn("IA avança em Maputo", out.text)
        self.assertIn("Jornal A", out.text)
        self.assertNotIn("Entendi as regras", out.text)

    def test_no_server_configured_is_explicit(self):
        p = fresh_pipeline()
        p.handle("Notícias de hoje")
        out = p.handle("tecnologia")
        self.assertIsInstance(out, Speak)
        self.assertIn("nao esta configurada", out.text)

    def test_server_down_is_explicit(self):
        p = fresh_pipeline()
        device.update({"news_base_url": "http://127.0.0.1:9"})  # porta sem servico
        p.handle("Notícias sobre desporto")
        out = p.handle("sim")  # sem pergunta pendente -> deve ser so resposta normal
        out = p.handle("notícias sobre desporto")
        self.assertIn("Nao consegui ligar", out.text)

    def test_server_error_and_invalid_json(self):
        base = self.serve(500, "{}")
        device.update({"news_base_url": base})
        out = fresh_pipeline().handle("notícias sobre economia")
        self.assertIn("codigo 500", out.text)
        base = self.serve(200, "isto nao e json")
        device.update({"news_base_url": base})
        out = fresh_pipeline().handle("notícias sobre economia")
        self.assertIn("resposta invalida", out.text)

    def test_old_news_is_not_presented_as_today(self):
        base = self.serve(200, json.dumps({"articles": [
            {"title": "Velha notícia", "source": "Arquivo",
             "published_at": (datetime.now(timezone.utc) - timedelta(days=30)).isoformat(),
             "summary": "", "url": ""},
            {"title": "Sem data", "source": "X", "published_at": None}]}))
        device.update({"news_base_url": base})
        out = fresh_pipeline().handle("notícias sobre cultura")
        self.assertIn("Nao encontrei noticias de hoje", out.text)
        self.assertIn("Velha notícia", out.text)
        self.assertNotIn("Sem data", out.text)

    def test_pick_a_news_item_to_deepen(self):
        base = self.serve(200, json.dumps({"articles": [
            {"title": "Primeira", "source": "A",
             "published_at": (datetime.now(timezone.utc) - timedelta(hours=1)).isoformat(),
             "summary": "Detalhe um.", "url": ""},
            {"title": "Segunda", "source": "B",
             "published_at": (datetime.now(timezone.utc) - timedelta(hours=2)).isoformat(),
             "summary": "Detalhe dois.", "url": ""}]}))
        device.update({"news_base_url": base})
        p = fresh_pipeline()
        p.handle("notícias sobre clima")
        out = p.handle("a segunda")
        self.assertIn("Segunda", out.text)
        self.assertIn("Detalhe dois", out.text)


class NotificationFlowTests(unittest.TestCase):
    def setUp(self):
        device.update({"notification_access": True, "notifications": [
            notif("com.whatsapp", "WhatsApp", "Ana", "Chegaste?", 0.2),
            notif("com.whatsapp", "WhatsApp", "Bruno", "Reunião às 10", 0.5),
            notif("com.whatsapp", "WhatsApp", "Carla", "Foto enviada", 1.0),
            notif("com.whatsapp", "WhatsApp", "Dani", "Bom dia", 2.0),
            notif("com.google.android.gm", "Gmail", "Loja", "Promoção", 0.1),
            notif("com.android.systemui", "Sistema", "Bateria", "Baixa", 0.1),
        ]})

    def test_example_from_spec(self):
        p = fresh_pipeline()
        device.update(json.loads(json.dumps({"notification_access": True, "notifications":
                                             device.current().notifications})))
        out = p.handle("Leia as minhas notificações.")
        self.assertIsInstance(out, AskClarification)
        self.assertIn("De qual aplicacao", out.question)
        out = p.handle("WhatsApp.")
        self.assertIn("mais recentes ou todas", out.question)
        out = p.handle("As mais recentes.")
        self.assertIsInstance(out, Speak)
        self.assertIn("Chegaste?", out.text)
        self.assertNotIn("Promoção", out.text)     # nao e WhatsApp
        self.assertNotIn("Bateria", out.text)      # notificacao de sistema ignorada

    def test_all_reads_in_chunks_with_continue_and_repeat_and_stop(self):
        p = fresh_pipeline()
        out = p.handle("Lê todas as notificações do WhatsApp")
        self.assertIn("Chegaste?", out.text)
        self.assertIn("continua", out.text)
        self.assertNotIn("Dani", out.text)
        self.assertIn("Parei", p.handle("para").text)        # interrompe a leitura
        self.assertIn("Nao ha mais", p.handle("continua").text)  # nada ficou em fila
        # repetir devolve a ultima fala
        self.assertEqual(p.handle("repete").text, "Nao ha mais nada para ler, Senhor.")

    def test_continue_reads_next_chunk_and_repeat_repeats_it(self):
        p = fresh_pipeline()
        p.handle("Lê todas as notificações do WhatsApp")
        rest = p.handle("continua")
        self.assertIn("Dani", rest.text)
        self.assertIn("Bom dia", rest.text)
        self.assertEqual(p.handle("repete").text, rest.text)

    def test_no_access_explains_how_to_enable(self):
        device.update({"notification_access": False, "notifications": []})
        out = fresh_pipeline().handle("Mostra as notificações do WhatsApp")
        self.assertIsInstance(out, Speak)
        self.assertIn("Acesso a notificacoes", out.text)

    def test_no_notifications_does_not_invent(self):
        device.update({"notification_access": True, "notifications": []})
        p = fresh_pipeline()
        p.handle("Lê as notificações do WhatsApp")
        out = p.handle("todas")
        self.assertIn("nao tenho notificacoes de whatsapp", out.text.lower())


class MessageFlowTests(unittest.TestCase):
    def setUp(self):
        device.update({})

    def test_whatsapp_send_with_confirmation(self):
        p = fresh_pipeline()
        out = p.handle("Envia uma mensagem para 853665738: oi, como estás?")
        self.assertIsInstance(out, AskClarification)   # canal em falta
        self.assertIn("WhatsApp ou por SMS", out.question)
        out = p.handle("WhatsApp")
        self.assertIsInstance(out, AskConfirmation)
        self.assertIn("+258 85 366 5738", out.question)
        self.assertIn("oi, como estás?", out.question)
        out = p.handle("sim")
        self.assertIsInstance(out, SpeakAndAct)
        self.assertEqual(out.intention.action, "SEND_MESSAGE")
        self.assertEqual(out.intention.params, {"channel": "whatsapp",
                                                "phone": "+258853665738",
                                                "text": "oi, como estás?"})

    def test_cancel_does_not_send(self):
        p = fresh_pipeline()
        p.handle("Envia mensagem para 853665738 por SMS: teste")
        out = p.handle("cancela")
        self.assertIsInstance(out, Speak)
        self.assertIn("Cancelado", out.text)
        self.assertEqual(p.context.dialog.state, "IDLE")
        self.assertIn("Nao ha nada", p.handle("sim").text)

    def test_no_as_confirmation_cancels(self):
        p = fresh_pipeline()
        p.handle("Envia mensagem para 853665738 por SMS: teste")
        self.assertIn("Cancelado", p.handle("não").text)

    def test_missing_recipient_and_invalid_number(self):
        p = fresh_pipeline()
        out = p.handle("Envia uma mensagem por SMS: olá")
        self.assertIn("Para que numero", out.question)
        out = p.handle("abc")
        self.assertIn("nao parece valido", out.question)
        out = p.handle("+258 84 123 4567")
        self.assertIsInstance(out, AskClarification)
        self.assertIn("Qual e a mensagem", out.question)
        out = p.handle("olá")
        self.assertIsInstance(out, AskConfirmation)
        self.assertIn("SMS", out.question)

    def test_message_is_not_routed_to_notifications(self):
        p = fresh_pipeline()
        out = p.handle("Envia uma mensagem para 853665738 no WhatsApp: bom dia")
        self.assertNotIn("notifica", (out.question if hasattr(out, "question") else out.text).lower())


class CallFlowTests(unittest.TestCase):
    def setUp(self):
        device.update({})

    def test_two_sims_asks_which_and_confirms(self):
        device.update({"sims": [{"index": 0, "label": "Vodacom"}, {"index": 1, "label": "Tmcel"}]})
        p = fresh_pipeline()
        out = p.handle("Liga para 853665738")
        self.assertIsInstance(out, AskClarification)
        self.assertIn("Qual SIM", out.question)
        out = p.handle("o SIM 2")
        self.assertIsInstance(out, AskConfirmation)
        self.assertIn("SIM 2", out.question)
        out = p.handle("sim")
        self.assertEqual(out.intention.action, "CALL")
        self.assertEqual(out.intention.params, {"phone": "+258853665738", "sim_index": 1})

    def test_sim_one_by_number_then_other(self):
        device.update({"sims": [{"index": 0, "label": ""}, {"index": 1, "label": ""}]})
        p = fresh_pipeline()
        p.handle("Liga para 853665738")
        p.handle("1")
        out = p.handle("sim")
        self.assertEqual(out.intention.params["sim_index"], 0)

    def test_explicit_sim_in_request_skips_question(self):
        device.update({"sims": [{"index": 0, "label": ""}, {"index": 1, "label": ""}]})
        out = fresh_pipeline().handle("Liga para 853665738 com o SIM 1")
        self.assertIsInstance(out, AskConfirmation)
        self.assertIn("SIM 1", out.question)

    def test_single_sim_no_question(self):
        device.update({"sims": [{"index": 0, "label": ""}]})
        out = fresh_pipeline().handle("Liga para 853665738")
        self.assertIsInstance(out, AskConfirmation)


class ContextTests(unittest.TestCase):
    def setUp(self):
        device.update({})

    def test_short_replies_follow_context(self):
        p = fresh_pipeline()
        p.handle("Liga para 853665738")  # sem SIM -> confirmacao direta
        self.assertIsInstance(p.handle("sim"), SpeakAndAct)

    def test_new_command_replaces_pending_question(self):
        p = fresh_pipeline()
        p.handle("Quais são as notícias de hoje?")
        out = p.handle("abre o whatsapp")
        self.assertIsInstance(out, SpeakAndAct)
        self.assertEqual(out.intention.action, "OPEN_APP")
        self.assertEqual(p.context.dialog.state, "IDLE")

    def test_close_app_is_refused_honestly(self):
        out = fresh_pipeline().handle("fecha o youtube")
        self.assertIsInstance(out, Refuse)

    def test_android_contract_dict(self):
        from kairo_brain import pipeline
        pipeline._PIPELINE = None
        device.update({})
        r = handle_for_android("Envia mensagem para 853665738 por SMS: teste")
        self.assertEqual(r["kind"], "ASK_CONFIRMATION")
        r = handle_for_android("sim")
        self.assertEqual(r["kind"], "SPEAK_AND_ACT")
        self.assertEqual(r["action"], "SEND_MESSAGE")
        self.assertEqual(json.loads(r["params"])["phone"], "+258853665738")
        pipeline._PIPELINE = None

    def test_no_invented_or_empty_replies(self):
        p = fresh_pipeline()
        for msg in ["olá", "xyz qwerty", "compra um carro", "sim", "não", "2", "continua",
                    "repete", "as mais recentes", "Programação"]:
            out = p.handle(msg)
            text = getattr(out, "text", None) or getattr(out, "question", None) or getattr(out, "reason", None) \
                or getattr(getattr(out, "intention", None), "action", "")
            self.assertTrue(text, msg)
            self.assertNotIn("Entendi as regras", str(text))


if __name__ == "__main__":
    unittest.main()
