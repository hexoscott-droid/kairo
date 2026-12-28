import os
import tempfile
import unittest

from support import fresh_pipeline  # noqa: F401
from kairo_brain import memory as MEM


class MemoryStoreTests(unittest.TestCase):
    def setUp(self):
        MEM.reset_for_tests()
        self.tmp = tempfile.mkdtemp()

    def tearDown(self):
        MEM.reset_for_tests()

    def test_facts_persist_across_instances(self):
        store = MEM.PlainFileStore(os.path.join(self.tmp, "m.json"))
        m1 = MEM.MemoryStorage(store)
        m1.add_fact("o teste funciona")
        m2 = MEM.MemoryStorage(store)              # simula reinicio
        self.assertEqual(m2.search_facts("teste"), ["o teste funciona"])

    def test_delete_and_dedup(self):
        m = MEM.MemoryStorage(MEM.PlainFileStore(os.path.join(self.tmp, "m.json")))
        m.add_fact("a")
        m.add_fact("a")
        self.assertEqual(m.count(), 1)
        self.assertEqual(m.delete_facts("a"), 1)
        self.assertEqual(m.count(), 0)

    def test_corrupted_store_is_empty_not_crash(self):
        class Broken:
            def load(self):
                return "{isto nao e json"
            def save(self, _t):
                pass
        m = MEM.MemoryStorage(Broken())
        self.assertEqual(m.count(), 0)

    def test_write_failure_is_reported(self):
        class ReadOnly:
            def load(self):
                return ""
            def save(self, _t):
                raise OSError("disco cheio")
        m = MEM.MemoryStorage(ReadOnly())
        m.add_fact("x")
        self.assertTrue(m.save_failed)
        self.assertEqual(m.search_facts("x"), ["x"])   # continua disponivel nesta sessao

    def test_android_style_store_used_by_pipeline(self):
        class Fake:
            def __init__(self):
                self.data = ""
            def load(self):
                return self.data
            def save(self, t):
                self.data = t
        from kairo_brain import pipeline
        pipeline._PIPELINE = None
        store = Fake()
        pipeline.handle_for_android("lembra-te que a reuniao e amanha", memory_store=store)
        self.assertIn("reuniao", store.data)
        pipeline._PIPELINE = None
        MEM.reset_for_tests()


if __name__ == "__main__":
    unittest.main()
