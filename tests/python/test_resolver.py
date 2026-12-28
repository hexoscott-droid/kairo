import unittest
from support import fresh_pipeline  # noqa: F401  (configura sys.path)

from kairo_brain.dialog import (ConversationStateMachine, Pending, resolve,
                                AWAITING_CHOICE, AWAITING_CONFIRM, AWAITING_SLOT, READING)


def machine(state, pending=None, **kw):
    sm = ConversationStateMachine()
    if pending is not None:
        sm.ask(pending)
    sm.state = state
    for k, v in kw.items():
        setattr(sm, k, v)
    return sm


class ResolverTests(unittest.TestCase):
    def test_idle_returns_none(self):
        self.assertIsNone(resolve("sim", ConversationStateMachine()))

    def test_confirm_yes_and_no(self):
        sm = machine(AWAITING_CONFIRM, Pending("ENVIAR_MENSAGEM", kind="confirm"))
        self.assertEqual(resolve("Sim.", sm).kind, "confirm_yes")
        self.assertEqual(resolve("sim, envia", sm).kind, "confirm_yes")
        self.assertEqual(resolve("não", sm).kind, "confirm_no")
        self.assertIsNone(resolve("abre o youtube", sm))

    def test_choice_ordinals_and_labels(self):
        opts = [("SIM 1", 0), ("SIM 2", 1)]
        sm = machine(AWAITING_CHOICE, Pending("LIGAR", kind="choice", options=opts))
        self.assertEqual(resolve("2", sm).value, 1)
        self.assertEqual(resolve("o segundo", sm).value, 1)
        self.assertEqual(resolve("SIM 1", sm).value, 0)
        self.assertEqual(resolve("o sim 2", sm).value, 1)

    def test_choice_other_one(self):
        opts = [("SIM 1", 0), ("SIM 2", 1)]
        sm = machine(AWAITING_CHOICE, Pending("LIGAR", kind="choice", options=opts), last_choice_index=0)
        self.assertEqual(resolve("o outro SIM", sm).value, 1)

    def test_choice_most_recent(self):
        opts = [("as mais recentes", "recent"), ("todas", "all")]
        sm = machine(AWAITING_CHOICE, Pending("LER_NOTIFICACOES", kind="choice", options=opts))
        self.assertEqual(resolve("As mais recentes.", sm).value, 0)
        self.assertEqual(resolve("todas", sm).value, 1)

    def test_slot_takes_plain_text_but_not_commands(self):
        sm = machine(AWAITING_SLOT, Pending("NOTICIAS", kind="slot"))
        self.assertEqual(resolve("Programação.", sm).value, "Programação.")
        self.assertIsNone(resolve("abre o youtube", sm, is_command=lambda t: True))

    def test_reading_controls(self):
        sm = machine(READING, reading_queue=["a"])
        self.assertEqual(resolve("continua", sm).kind, "continue")
        self.assertEqual(resolve("repete", sm).kind, "repeat")
        self.assertEqual(resolve("para", sm).kind, "stop")


if __name__ == "__main__":
    unittest.main()
