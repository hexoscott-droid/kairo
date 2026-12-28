import os
import re
import unittest

from support import ROOT, BRAIN_DIR  # noqa: F401
from kairo_brain import tools

KOTLIN_DISPATCHER = os.path.join(ROOT, "app", "src", "main", "java", "com", "kairo",
                                 "android", "control", "ActionDispatcher.kt")


class ToolCatalogAuditTests(unittest.TestCase):
    def setUp(self):
        with open(KOTLIN_DISPATCHER, encoding="utf-8") as f:
            self.kotlin = f.read()

    def test_ids_are_unique(self):
        ids = [t.id for t in tools.CATALOG]
        self.assertEqual(len(ids), len(set(ids)))

    def test_functional_tools_have_real_executor(self):
        for t in tools.CATALOG:
            if t.status != tools.FUNCIONAL:
                continue
            self.assertTrue(t.executor, f"{t.id} sem executor")
            if t.executor == "android":
                self.assertRegex(self.kotlin, rf'"{t.id}"\s*->', f"{t.id} sem ramo no ActionDispatcher")
            elif t.executor.startswith("python:"):
                mod = t.executor.split(":", 1)[1]
                self.assertTrue(os.path.exists(os.path.join(BRAIN_DIR, "kairo_brain", mod + ".py")),
                                f"{t.id} sem modulo {mod}")

    def test_pending_tools_are_not_marked_functional(self):
        for t in tools.CATALOG:
            if t.status == tools.PENDENTE:
                self.assertEqual(t.executor, "", f"{t.id} pendente nao deve ter executor")

    def test_confirmation_for_real_world_actions(self):
        self.assertTrue(tools.get("CALL").confirmation)
        self.assertTrue(tools.get("SEND_MESSAGE").confirmation)
        self.assertFalse(tools.get("GET_TIME").confirmation)

    def test_missing_params_validation(self):
        self.assertEqual(tools.missing_params("SEND_MESSAGE", {"channel": "sms"}), ["phone", "text"])
        self.assertEqual(tools.missing_params("NO_SUCH", {}), ["tool"])

    def test_permissions_declared_match_manifest(self):
        with open(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"), encoding="utf-8") as f:
            manifest = f.read()
        for perm in {t.permission for t in tools.CATALOG if t.permission.startswith("android.permission.")}:
            self.assertIn(perm, manifest, f"{perm} usada mas nao declarada")


if __name__ == "__main__":
    unittest.main()
