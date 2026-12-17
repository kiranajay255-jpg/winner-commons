"""Synthetic devices on real connected sockets, no production profiles."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import secrets
import socket
import sys
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from trusted_devices import Devices, new_code


def link(a, b, key, pin="", other=None):
    sockets = socket.socketpair()
    def side(n, store, code):
        with sockets[n] as sock:
            return store.handshake(sock, bool(n), key, code)
    with ThreadPoolExecutor(2) as pool:
        one = pool.submit(side, 0, a, pin)
        two = pool.submit(side, 1, b, pin if other is None else other)
        left, right = one.result(), two.result()
        assert left[0] == right[0]
        assert left[1] == b.data["id"] and right[1] == a.data["id"]
        return left[0]


def profiles(root, key):
    for folder in ("a","b"):
        (root/folder).mkdir(exist_ok=True)
    return [Devices(root/p, "library", key) for p in ("a","b")]


def test_pair_restart_rename_revoke(tmp_path):
    key = secrets.token_bytes(32)
    a,b = profiles(tmp_path,key)
    with pytest.raises(ValueError):
        link(a,b,key)
    link(a,b,key,new_code())
    first = link(a,b,key)
    peer = b.data["id"]
    a.manage("rename",peer,"Display")
    assert b"Display" not in a.path.read_bytes()
    assert a.data["peers"][peer]["secret"].encode() not in a.path.read_bytes()
    a,b = profiles(tmp_path,key)
    assert a.manage()["peers"][0]["name"]=="Display"
    assert first != link(a,b,key)
    a.manage("revoke",peer)
    with pytest.raises((ValueError,ConnectionError,OSError)):
        link(a,b,key)
    assert not profiles(tmp_path,key)[0].manage()["peers"]
    link(a,b,key,new_code())
    link(a,b,key)


def test_wrong_code_and_tampering(tmp_path):
    from cryptography.exceptions import InvalidTag
    key=secrets.token_bytes(32)
    a,b=profiles(tmp_path,key)
    with pytest.raises((InvalidTag, ConnectionError, OSError)):
        link(a,b,key,"000000000001","000000000002")
    assert not a.path.exists() and not b.path.exists()
    link(a,b,key,new_code())
    with pytest.raises(ValueError):
        profiles(tmp_path,secrets.token_bytes(32))
    a.path.write_bytes(a.path.read_bytes()[:-1])
    with pytest.raises(ValueError):
        profiles(tmp_path,key)
