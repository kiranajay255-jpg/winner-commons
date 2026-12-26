from contextlib import closing
"""Opaque snapshot relay. Bind only to loopback behind an authenticated TLS endpoint."""
import hashlib
import hmac
import os
import re
import sqlite3
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

LIMIT = 48 * 1024 * 1024
PREFIX = "/winner-sync/v1/"


def server(db, ticket, port=0):
    if not re.fullmatch(r"[a-f0-9]{64}", ticket):
        raise ValueError("Require a separately provisioned 32-byte access key")
    with closing(sqlite3.connect(db)) as con:
        con.execute("CREATE TABLE IF NOT EXISTS snapshots(slot TEXT,rev INTEGER,data BLOB,PRIMARY KEY(slot,rev))")

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, code, data=b"", revision=None):
            self.send_response(code)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(len(data)))
            if revision is not None:
                self.send_header("X-Revision", str(revision))
                if data:
                    self.send_header("X-Digest", hashlib.sha256(data).hexdigest())
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)

        def handle_snapshot(self):
            self.connection.settimeout(40)
            if not hmac.compare_digest(self.headers.get("Authorization", "").encode(), ("Bearer "+ticket).encode()):
                return self.reply(401)
            target = self.path.removeprefix(PREFIX)
            if not self.path.startswith(PREFIX) or target not in ("local", "pc", "local/previous", "pc/previous"):
                return self.reply(404)
            slot = target.split("/")[0]
            put = self.command == "PUT"
            if put:
                if "/" in target or self.headers.get("Transfer-Encoding") or len(self.headers.get_all("Content-Length", [])) != 1:
                    return self.reply(400)
                size = self.headers["Content-Length"]
                if not re.fullmatch(r"[0-9]{1,8}", size) or not 49 <= int(size) <= LIMIT:
                    return self.reply(413)
                data = self.rfile.read(int(size))
                if len(data) != int(size) or not data.startswith(b"WINM1"):
                    return self.reply(422)
                if self.headers.get("X-Digest") != hashlib.sha256(data).hexdigest():
                    return self.reply(422)
            with closing(sqlite3.connect(db)) as con:
                con.execute("BEGIN IMMEDIATE" if put else "BEGIN")
                rev = con.execute("SELECT coalesce(max(rev),0) FROM snapshots WHERE slot=?", (slot,)).fetchone()[0]
                if put:
                    if self.headers.get("X-Revision") != str(rev):
                        return self.reply(409, revision=rev)
                    rev += 1
                    con.execute("INSERT INTO snapshots VALUES(?,?,?)", (slot, rev, data))
                    con.execute("DELETE FROM snapshots WHERE slot=? AND rev<?", (slot, rev-2))
                    con.commit()
                    return self.reply(201, revision=rev)
                if "/" in target:
                    rev -= 1
                if rev <= 0:
                    return self.reply(404, revision=0)
                if self.command == "HEAD":
                    return self.reply(200, revision=rev)
                data = con.execute("SELECT data FROM snapshots WHERE slot=? AND rev=?", (slot,rev)).fetchone()[0]
                return self.reply(200, data, rev)

        do_HEAD = do_GET = do_PUT = handle_snapshot

    return HTTPServer(("127.0.0.1", port), Handler)


if __name__ == "__main__":
    os.umask(0o077)
    server(os.environ["WINNER_RELAY_DB"], Path(os.environ["WINNER_RELAY_KEY"]).read_text().strip(),
           int(os.environ.get("WINNER_RELAY_PORT", "19343"))).serve_forever()
