"""Ephemeral, same-library LAN discovery. No names, ids or business data in packets."""
import hashlib
import hmac
import os
import socket
import threading
import time
from contextlib import contextmanager

PORT = 18464
MAGIC = b"WD22"


def proof(key, role, nonce):
    return hmac.digest(key, MAGIC + role + nonce, hashlib.sha256)[:16]


def packet(key, nonce):
    return MAGIC + nonce + proof(key, b"?", nonce)


def answer(key, request, address):
    if len(request) != 36 or not hmac.compare_digest(request, packet(key, request[4:20])):
        return None
    return MAGIC + proof(key, b"!" + socket.inet_aton(address), request[4:20])


def destinations(interfaces):
    import ipaddress
    from wire_sync import lan
    targets = set()
    for ip, prefix in interfaces:
        if type(prefix) is int and 8 <= prefix <= 30:
            try:
                network = ipaddress.IPv4Network((lan(ip), prefix), strict=False)
                targets.add(lan(str(network.broadcast_address)))
            except ValueError:
                continue
    return sorted(targets) or ["255.255.255.255"]


def find(key, destination=None, duration=2.0, interfaces=None):
    from wire_sync import lan
    if destination is None and interfaces is None:
        from lan_network import candidate_addresses
        interfaces = [(r["address"], r["prefix"]) for r in candidate_addresses()]
    targets = [destination] if destination else destinations(interfaces)
    nonce = os.urandom(16)
    request = packet(key, nonce)
    peers = set()
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        end = time.monotonic() + duration
        retry = 0
        while time.monotonic() < end and len(peers) < 12:
            if time.monotonic() >= retry:
                for target in targets:
                    try:
                        sock.sendto(request, (target, PORT))
                    except OSError:
                        continue
                retry = time.monotonic() + 0.6
            sock.settimeout(0.2)
            try:
                reply, (address, port) = sock.recvfrom(64)
                if port == PORT and hmac.compare_digest(reply, answer(key, request, address)):
                    peers.add(lan(address))
            except (socket.timeout, ConnectionResetError, ValueError):
                continue
    return sorted(peers)


@contextmanager
def advertise(key, address):
    """Discovery is optional. A blocked UDP port must not break QR or manual sync."""
    from wire_sync import lan
    stop = threading.Event()
    def serve():
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            try:
                sock.bind(("", PORT))
                sock.settimeout(0.2)
                while not stop.is_set():
                    try:
                        request, (ip, port) = sock.recvfrom(64)
                        reply = answer(key, request, address)
                        if reply and not stop.is_set():
                            sock.sendto(reply, (lan(ip), port))
                    except (socket.timeout, ValueError):
                        continue
            except OSError:
                return
    thread = threading.Thread(target=serve, daemon=True)
    thread.start()
    try:
        yield
    finally:
        stop.set()
        thread.join(0.5)
