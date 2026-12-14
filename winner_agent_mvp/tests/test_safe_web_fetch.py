import socket
from unittest.mock import patch, MagicMock
import pytest
from safe_web_fetch import public_target, fetch_public_text, PinnedConnection


@pytest.mark.parametrize('address', ['127.0.0.1', '10.0.0.1', '169.254.169.254', '::1', 'fc00::1'])
def test_private_dns_is_rejected(address):
    with patch('safe_web_fetch.socket.getaddrinfo', return_value=[(socket.AF_INET, 1, 6, '', (address, 80))]):
        with pytest.raises(ValueError):
            public_target('http://example.com/')


def test_redirect_to_private_is_rejected():
    response = MagicMock(status=302)
    response.getheader.return_value = 'http://127.0.0.1/'
    connection = MagicMock()
    connection.getresponse.return_value = response
    with patch('safe_web_fetch.socket.getaddrinfo', side_effect=[[(2, 1, 6, '', ('8.8.8.8', 80))], [(2, 1, 6, '', ('127.0.0.1', 80))]]), patch('safe_web_fetch.PinnedConnection', return_value=connection):
        with pytest.raises(ValueError):
            fetch_public_text('http://example.com/')
    assert connection.close.called


def test_connection_uses_validated_address():
    with patch('safe_web_fetch.socket.create_connection') as connect:
        PinnedConnection('example.com', 80, '8.8.8.8', False).connect()
        connect.assert_called_once_with(('8.8.8.8', 80), 15)
