"""Isolate legacy module-level stores during test collection."""
import os
from pathlib import Path
from fixture_secret import PASSWORD
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
_root = tempfile.TemporaryDirectory(prefix="commons-tests-")
for key in list(os.environ):
    if key.startswith(("WINNER_", "COMMONS_AI_")):
        del os.environ[key]
for kind in ("DATA", "BACKUP", "OUTPUT", "ATTACHMENTS", "LOGS", "KNOWLEDGE"):
    path = Path(_root.name) / kind
    path.mkdir()
    os.environ[f"WINNER_AGENT_{kind}_DIR"] = str(path)
os.environ["WINNER_ADMIN_INITIAL_PASSWORD"] = PASSWORD
