"""Discovery exercises real datagrams without needing a LAN."""
from pathlib import Path
import socket
import sys
from unittest.mock import patch
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import peer_discovery as discovery
import wire_sync


def test_mobile_manifest():
    import json
    root = Path(__file__).resolve().parents[2]
    assert "peer_discovery.py" in json.loads((root/"winner_android/scripts/club-files.json").read_text("utf8"))


def test_discovery_authentication():
    key = bytes(range(32))
    packet = discovery.packet(key, bytes(16))
    assert discovery.answer(key, packet[:-1], "10.1.2.3") is None
    assert discovery.answer(key[::-1], packet, "10.1.2.3") is None
    assert discovery.answer(key, packet, "10.1.2.3") != discovery.answer(key, packet, "10.1.2.4")
    assert discovery.answer(key, packet, "10.1.2.3") != discovery.answer(
        key, discovery.packet(key, bytes(range(16))), "10.1.2.3")


def test_directed_broadcast():
    assert discovery.destinations([("192.168.4.23", 24), ("10.2.3.4", 20), ("100.90.0.1", 16)]) == [
        "10.2.15.255", "192.168.4.255"]
    assert discovery.destinations([]) == ["255.255.255.255"]


def test_discovery_window():
    with socket.socket(type=socket.SOCK_DGRAM) as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    key = bytes(range(32))
    with patch.object(discovery, "PORT", port), patch.object(wire_sync, "lan", lambda ip: ip):
        with discovery.advertise(key, "127.0.0.1"):
            assert discovery.find(key[::-1], "127.0.0.1", .3) == []
            assert discovery.find(key, "127.0.0.1", 1.3) == ["127.0.0.1"]
        assert discovery.find(key, "127.0.0.1", .3) == []
