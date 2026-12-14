"""Shared only inside the temporary test process."""
import secrets

PASSWORD = "T9a" + secrets.token_hex(16)
