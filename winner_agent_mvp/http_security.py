"""Bounded HTTP admission controls; keys live only in process memory."""

from collections import deque
import hashlib
import ipaddress
import threading
import time
from http.server import ThreadingHTTPServer


ALLOWED_ORIGINS = {
    "http://127.0.0.1:8080",
    "http://localhost:8080", "http://127.0.0.1:8080",
    "http://localhost:8081", "http://127.0.0.1:8081",
}


def client_ip(peer, real_ip=""):
    address = ipaddress.ip_address(peer)
    if address.is_loopback and real_ip:
        try:
            return str(ipaddress.ip_address(real_ip))
        except ValueError:
            pass
    return str(address)


class RequestLimiter:
    def __init__(self, clock=time.monotonic, capacity=10000):
        self.clock = clock
        self.capacity = capacity
        self.buckets = {}
        self.lock = threading.Lock()

    def allow(self, rules):
        """Atomically apply independent (key, limit, window_seconds) buckets."""
        now = self.clock()
        with self.lock:
            for key in list(self.buckets):
                events, window = self.buckets[key]
                while events and events[0] <= now - window:
                    events.popleft()
                if not events:
                    del self.buckets[key]
            prepared = []
            for key, limit, window in rules:
                key = hashlib.sha256(key.encode("utf-8")).hexdigest()
                if key not in self.buckets:
                    if len(self.buckets) >= self.capacity:
                        return False
                    self.buckets[key] = (deque(), window)
                events = self.buckets[key][0]
                if len(events) >= limit:
                    return False
                prepared.append(events)
            for events in prepared:
                events.append(now)
            return True


REQUEST_LIMITER = RequestLimiter()


class BoundedHTTPServer(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, *args, **kwargs):
        self.slots = threading.BoundedSemaphore(64)
        super().__init__(*args, **kwargs)

    def process_request(self, request, client_address):
        if not self.slots.acquire(blocking=False):
            request.settimeout(1)
            try:
                request.sendall(b"HTTP/1.0 503 Service Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n")
            except OSError:
                pass
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except Exception:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()


def invalidate_sessions(manager, username):
    for token, session in list(manager.sessions.items()):
        if session.get("username") == username:
            manager.sessions.pop(token, None)
