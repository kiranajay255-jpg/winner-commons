"""Exercise the public entry point with fresh processes and no external API."""
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
from urllib.request import Request, urlopen
from urllib.error import HTTPError

import pytest

ROOT = Path(__file__).resolve().parents[2]


def test_demo():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    url = f"http://127.0.0.1:{port}"
    with tempfile.TemporaryDirectory() as folder:
        env = dict(os.environ, COMMONS_ORG="<Studio>", COMMONS_PORT=str(port),
                   TMP=folder, TEMP=folder, TMPDIR=folder, PYTHONIOENCODING="utf8")
        # Simulate Ctrl+C so the server can release its working directory on Windows.
        harness = ("import _thread,runpy,sys,threading; "
                   "threading.Thread(target=lambda:(sys.stdin.readline(),_thread.interrupt_main()),daemon=True).start(); "
                   "sys.argv.pop(0);runpy.run_path(sys.argv[0],run_name='__main__')")
        proc = subprocess.Popen([sys.executable, "-u", "-c", harness, str(ROOT / "run.py"), "--demo"],
                                stdin=subprocess.PIPE,
                                env=env, stdout=subprocess.PIPE, encoding="utf8")
        try:
            password = None
            for line in proc.stdout:
                if "管理员密码" in line:
                    password = line.split()[-1]
                if "Ctrl+C" in line:
                    break
            assert password
            def fetch(path, body=None, **headers):
                req = Request(url + path, json.dumps(body).encode() if body else None,
                              {"Content-Type":"application/json", **headers})
                with urlopen(req, timeout=6) as response:
                    return response.read().decode()
            assert "&lt;Studio&gt;" in fetch("/")
            with pytest.raises(HTTPError) as exc:
                fetch("/", Origin="https://example.org")
            assert exc.value.code == 403
            auth = json.loads(fetch("/api/auth/login", dict(username="admin", password=password)))
            headers = {"Authorization": "Bearer " + auth["token"]}
            for path, expected in [("projects","纸桥实验室"), ("tasks","路线草图"), ("competitions","虚构创意验证赛")]:
                assert expected in str(json.loads(fetch("/api/" + path, **headers)))
        finally:
            proc.stdin.close()
            try:
                assert proc.wait(timeout=10) == 0
            finally:
                if proc.poll() is None:
                    proc.kill()
                    proc.wait()
        assert not list(Path(folder).glob("commons-*"))


def test_reject_existing_directory(tmp_path):
    marker = tmp_path / "original"
    marker.write_text("unchanged")
    result = subprocess.run([sys.executable, str(ROOT / "run.py")],
                            env=dict(os.environ, COMMONS_HOME=str(tmp_path)), timeout=10)
    assert result.returncode == 2
    assert list(tmp_path.iterdir()) == [marker]


def test_provider_opt_in(monkeypatch):
    from core.ai_service import AIService
    from fixture_secret import PASSWORD

    monkeypatch.delenv("COMMONS_AI_KEY", raising=False)
    monkeypatch.setenv("OPENAI_API_KEY", PASSWORD)
    monkeypatch.setenv("DEEPSEEK_API_KEY", PASSWORD)
    assert not AIService().enabled
    monkeypatch.setenv("COMMONS_AI_KEY", PASSWORD)
    monkeypatch.setenv("COMMONS_AI_URL", "http://example.invalid")
    monkeypatch.setenv("COMMONS_AI_MODEL", "example")
    assert not AIService().enabled
    monkeypatch.setenv("COMMONS_AI_URL", "https://example.invalid")
    assert AIService().enabled
