"""Fetch public web pages with DNS pinning and checked redirects."""
import http.client
import ipaddress
import socket
import ssl
from urllib.parse import urlsplit, urljoin
from html import unescape
import re


def public_target(url):
    if not isinstance(url, str) or len(url) > 2048:
        raise ValueError("无效链接")
    parsed = urlsplit(url)
    if parsed.scheme not in ('http', 'https') or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("仅允许公网 HTTP/HTTPS 链接")
    port = parsed.port or (443 if parsed.scheme == 'https' else 80)
    if port not in (80, 443):
        raise ValueError("仅允许标准网页端口")
    addresses = socket.getaddrinfo(parsed.hostname, port, type=socket.SOCK_STREAM)
    if not addresses or any(not ipaddress.ip_address(item[4][0]).is_global for item in addresses):
        raise ValueError("禁止访问内网、保留地址及云元数据")
    return parsed, port, addresses[0][4][0]


class PinnedConnection(http.client.HTTPConnection):
    def __init__(self, host, port, address, secure):
        super().__init__(host, port, timeout=15)
        self.address, self.secure = address, secure

    def connect(self):
        self.sock = socket.create_connection((self.address, self.port), self.timeout)
        if self.secure:
            self.sock = ssl.create_default_context().wrap_socket(self.sock, server_hostname=self.host)


def fetch_public_text(url, *, https_only=False):
    for _ in range(6):
        if https_only and urlsplit(url).scheme != "https":
            raise ValueError("赛事来源仅支持 HTTPS")
        parsed, port, address = public_target(url)
        connection = PinnedConnection(parsed.hostname, port, address, parsed.scheme == 'https')
        try:
            target = parsed.path or '/'
            if parsed.query:
                target += '?' + parsed.query
            connection.request('GET', target, headers={'User-Agent': 'WinnerKnowledgeBot/2.1', 'Accept-Encoding': 'identity'})
            response = connection.getresponse()
            if response.status in (301, 302, 303, 307, 308):
                location = response.getheader('Location')
                if not location:
                    raise ValueError('重定向缺少地址')
                url = urljoin(url, location)
                continue
            if response.status != 200:
                raise ValueError('网页返回异常状态')
            raw = response.read(2_000_001)
            if len(raw) > 2_000_000:
                raise ValueError('网页内容过大')
            return unescape(re.sub(r'<[^>]+>', ' ', raw.decode('utf-8', errors='ignore')))
        finally:
            connection.close()
    raise ValueError('网页重定向次数过多')
