"""Single release version source shared by source runs and the packaged EXE."""

import json
import os
from pathlib import Path

DEFAULT_VERSION = "V2.2"


def _settings_candidates():
    configured = os.environ.get("WINNER_AGENT_CONFIG_DIR")
    if configured:
        yield Path(configured) / "settings.json"
    yield Path.cwd() / "config" / "settings.json"
    yield Path(__file__).resolve().parents[1] / "config" / "settings.json"


def get_version():
    """Return the release version, falling back safely for damaged installs."""
    for path in _settings_candidates():
        try:
            with path.open("r", encoding="utf-8") as handle:
                value = json.load(handle).get("version")
            if isinstance(value, str) and value.strip():
                return value.strip()
        except (OSError, ValueError, TypeError):
            continue
    return DEFAULT_VERSION


VERSION = get_version()
