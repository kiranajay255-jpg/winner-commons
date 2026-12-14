"""Local-only entry point. Set runtime directories before importing the legacy services."""
import argparse
import json
import os
import sys
import tempfile
from datetime import date, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parent
APP = ROOT / "winner_agent_mvp"


def seed(server):
    example = json.loads((ROOT / "examples" / "studio.json").read_text(encoding="utf-8"))
    for row in example["projects"]:
        key = server.project_engine.create_project(row["name"], row["goal"], row["lead"])
        due = (date.today() + timedelta(days=row["days"])).isoformat()
        server.task_engine.create_task(row["task"], key, row["lead"], due, row["output"],
                                       row["check"], collaborators=["伙伴乙"],
                                       dependencies="确认模拟样本", risks="样本不足")
    server.competition_engine.add_competition("虚构创意验证赛", (date.today() + timedelta(days=14)).isoformat())


def main():
    parser = argparse.ArgumentParser(description="Winner Commons · local workspace")
    parser.add_argument("--demo", action="store_true", help="Temporary synthetic workspace")
    args = parser.parse_args()
    if not 0 <= int(os.getenv("COMMONS_LEAD_DAYS", "7")) <= 90:
        parser.error("COMMONS_LEAD_DAYS must be 0–90")
    port = int(os.getenv("COMMONS_PORT", "8080"))
    if not 1024 <= port <= 65535:
        parser.error("COMMONS_PORT must be 1024–65535")
    temporary = tempfile.TemporaryDirectory(prefix="commons-") if args.demo else None
    home = Path(temporary.name if temporary else os.getenv("COMMONS_HOME") or
                Path.home() / ".winner-commons").expanduser().resolve()
    if home.is_relative_to(ROOT):
        parser.error("Use a data directory outside the source checkout")
    marker = home / ".commons"
    if home.exists() and any(home.iterdir()) and not marker.exists():
        parser.error("Choose an empty COMMONS_HOME, not an existing database")
    home.mkdir(mode=0o700, parents=True, exist_ok=True)
    marker.touch()
    for key in list(os.environ):
        if key.startswith(("WINNER_", "DEEPSEEK_")) or (args.demo and key.startswith("COMMONS_AI_")):
            del os.environ[key]
    for key, name in {"DATA":"data", "LOGS":"logs", "BACKUP":"backups", "OUTPUT":"output",
                      "ATTACHMENTS":"attachments", "KNOWLEDGE":"knowledge"}.items():
        folder = home / name
        folder.mkdir(exist_ok=True)
        os.environ[f"WINNER_AGENT_{key}_DIR"] = str(folder)
    os.environ.update(WINNER_AGENT_WEB_DIR=str(APP / "v2.0"), WINNER_AGENT_CONFIG_DIR=str(APP / "config"))
    os.chdir(home)
    sys.path.insert(0, str(APP))
    import web_server as server

    origin = f"http://127.0.0.1:{port}"
    server.ALLOWED_ORIGINS.clear()
    server.ALLOWED_ORIGINS.add(origin)

    class LocalHandler(server.AgentHandler):
        def parse_request(self):
            if not super().parse_request():
                return False
            if self.headers.get("Host") != origin[7:] or self.headers.get("Origin", origin) != origin:
                self.send_error(403)
                return False
            if self.path.split("?")[0].startswith(("/api/key/", "/api/keys")):
                self.send_error(403)
                return False
            return True

    with server.BoundedHTTPServer(("127.0.0.1", port), LocalHandler) as http:
        if args.demo:
            seed(server)
        print(f"Winner Commons  {origin}  | admin | Ctrl+C", flush=True)
        try:
            http.serve_forever()
        except KeyboardInterrupt:
            pass
        finally:
            os.chdir(ROOT)
            if temporary:
                temporary.cleanup()


if __name__ == "__main__":
    main()
