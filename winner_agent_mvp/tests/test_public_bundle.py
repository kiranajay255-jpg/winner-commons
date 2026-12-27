"""Keep runtime files out of repository releases and check embedded module inputs."""
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]


def test_club_files():
    files = json.loads((ROOT / "winner_android/scripts/club-files.json").read_text(encoding="utf8"))
    assert len(files) == len(set(files))
    for item in files:
        path = ROOT / "winner_agent_mvp" / item
        assert path.resolve().is_relative_to((ROOT / "winner_agent_mvp").resolve())
        assert path.is_file()
        assert path.suffix in {".py", ".html", ".js", ".css", ".json"}
        assert "tests" not in path.relative_to(ROOT).parts
    assert {"web_server.py", "v2.0/index.html", "core/engine.py", "v2.0/connect48.css", "v2.0/connect48.js", "v2.0/notify48.js"} <= set(files)


def test_android_dependencies():
    dependencies = (ROOT / "requirements-android.txt").read_text(encoding="utf8")
    assert "certifi==" in dependencies


def test_navigation():
    pages = list(ROOT.glob("*.md")) + list((ROOT / "docs").rglob("*.md"))
    for page in pages:
        for link in re.findall(r"\]\(([^) ]+)\)", page.read_text(encoding="utf8")):
            if link.startswith(("https://", "http://", "#")):
                continue
            target = (page.parent / link.split("#")[0]).resolve()
            assert target.is_relative_to(ROOT) and target.exists(), (page.name, link)
