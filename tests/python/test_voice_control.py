"""Comandos de controlo da voz (Fase 2): reconhecimento e exclusoes."""
import unittest

from support import BRAIN_DIR  # noqa: F401
from kairo_brain import voice_control as VC


class VoiceControlTests(unittest.TestCase):
    def test_sair_da_conversa(self):
        for frase in ["Para de ouvir.", "até logo", "Fim da conversa!", "sair"]:
            self.assertEqual(VC.parse(frase), VC.STOP_CONVERSATION, frase)

    def test_velocidade(self):
        self.assertEqual(VC.parse("fala mais devagar"), VC.SLOWER)
        self.assertEqual(VC.parse("Mais devagar, por favor"), VC.SLOWER)
        self.assertEqual(VC.parse("fala mais depressa"), VC.FASTER)
        self.assertEqual(VC.parse("mais rápido"), VC.FASTER)

    def test_repetir(self):
        for frase in ["repete", "Repete isso.", "pode repetir", "diz outra vez"]:
            self.assertEqual(VC.parse(frase), VC.REPEAT, frase)

    def test_para_sozinho_vai_ao_cerebro(self):
        # "para" para a leitura de notificacoes: nunca e comando de voz.
        self.assertEqual(VC.parse("para"), VC.NONE)

    def test_frase_longa_com_palavra_nao_e_comando(self):
        self.assertEqual(VC.parse("abre o ficheiro e lê devagar as notícias de hoje"), VC.NONE)
        self.assertEqual(VC.parse("sair do WhatsApp"), VC.NONE)
        self.assertEqual(VC.parse("que horas são"), VC.NONE)

    def test_vazio(self):
        self.assertEqual(VC.parse(""), VC.NONE)
        self.assertEqual(VC.parse("   "), VC.NONE)
        self.assertEqual(VC.parse(None), VC.NONE)


if __name__ == "__main__":
    unittest.main()
