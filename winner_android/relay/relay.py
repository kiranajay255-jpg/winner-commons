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

        con.execute("CREATE TABLE IF NOT EXISTS deltas(space TEXT,seq INTEGER,body BLOB,PRIMARY KEY(space,seq))")

    class Handler(BaseHTTPRequestHandler):
        def delta(self, space, cursor):
            data = None
            if self.command == "PUT":
                lengths = self.headers.get_all("Content-Length", [])
                if self.headers.get("Transfer-Encoding") or len(lengths)!=1 or not re.fullmatch(r"[0-9]{1,7}",lengths[0]):
                    return self.reply(400)
                n = int(lengths[0])
                if not 32 <= n <= 4*1024*1024:
                    return self.reply(413)
                data = self.rfile.read(n)
                if len(data)!=n or not data.startswith(b"W44:") or hashlib.sha256(data).hexdigest()!=self.headers.get("X-Digest"):
                    return self.reply(422)
            with closing(sqlite3.connect(db)) as con:
                con.execute("BEGIN IMMEDIATE" if data else "BEGIN")
                last = con.execute("SELECT coalesce(max(seq),0) FROM deltas WHERE space=?", (space,)).fetchone()[0]
                if cursor>last or (data and cursor!=last):
                    return self.reply(409, revision=last)
                if data:
                    if con.execute("SELECT coalesce(sum(length(body)),0) FROM deltas").fetchone()[0]+len(data)>512*1024*1024:
                        return self.reply(507)
                    con.execute("INSERT INTO deltas VALUES(?,?,?)",(space,last+1,data))
                    con.commit()
                    return self.reply(201,revision=last+1)
                if cursor==last or self.command=="HEAD":
                    return self.reply(200,revision=last)
                row=con.execute("SELECT body FROM deltas WHERE space=? AND seq=?",(space,cursor+1)).fetchone()
                return self.reply(200,row[0],cursor+1)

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
            match=re.fullmatch(PREFIX+r"delta/([a-f0-9]{64})/([0-9]{1,12})",self.path)
            if match:
                return self.delta(match[1],int(match[2]))
            target = self.path.removeprefix(PREFIX)
            if not self.path.startswith(PREFIX) or target not in ("local", "pc", "local/previous", "pc/previous"):
                return self.reply(404)
            slot = target.split("/")[0]
            put = self.command == "PUT"
            if put:
                if self.headers.get("Transfer-Encoding") or len(self.headers.get_all("Content-Length", [])) != 1:
                    return self.reply(400)
                size = self.headers["Content-Length"]
                if "/" in target:
                    # Consume small authenticated rejected writes before closing on Windows.
                    if re.fullmatch(r"[0-9]{1,5}",size) and int(size)<=65536:
                        self.rfile.read(int(size))
                    return self.reply(400)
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
