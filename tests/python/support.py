"""Ajuda comum: torna kairo_brain importavel a partir do repositorio."""
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
BRAIN_DIR = os.path.join(ROOT, "app", "src", "main", "python")
if BRAIN_DIR not in sys.path:
    sys.path.insert(0, BRAIN_DIR)


def fresh_pipeline():
    """Pipeline novo (contexto limpo). O estado do dispositivo e definido por cada teste."""
    from kairo_brain import pipeline
    return pipeline.Pipeline()


def ms(hours_ago: float = 0.0):
    """Epoch em ms de ha N horas (relativo a agora)."""
    import time
    return int((time.time() - hours_ago * 3600) * 1000)
