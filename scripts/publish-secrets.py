#!/usr/bin/env python3
"""Encrypts the app's keys so the TV can fetch them from this public repository.

GitHub never hands a secret back, and this repository is public, so the keys
cannot be published as they are. This script, run by a workflow that can see
the secrets, encrypts them with a passphrase and writes config/secrets.enc.
The app downloads that file and decrypts it with the same passphrase, typed
once on the TV (Settings → Ask AI → Pull key from GitHub).

Anyone can download the encrypted file, so the passphrase is all that protects
the keys. It must be long and random; this script refuses a short one.

Reads from the environment:
    SECRETS_PASSPHRASE     the passphrase (at least 16 characters)
    OPEN_ROUTER_API_KEY    the OpenRouter key

Format: JSON with base64 fields. Key = PBKDF2-HMAC-SHA256(passphrase, salt,
iterations), 32 bytes. Data = AES-256-GCM(key, nonce, plaintext JSON), with the
16-byte tag appended.
"""
import base64
import json
import os
import sys
from pathlib import Path

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.pbkdf2 import PBKDF2HMAC

OUT = Path(__file__).resolve().parent.parent / "config" / "secrets.enc"
ITERATIONS = 300_000
MIN_PASSPHRASE = 16


def derive(passphrase, salt, iterations):
    return PBKDF2HMAC(algorithm=hashes.SHA256(), length=32, salt=salt, iterations=iterations) \
        .derive(passphrase.encode("utf-8"))


def encrypt(secrets, passphrase, salt=None, nonce=None):
    salt = salt or os.urandom(16)
    nonce = nonce or os.urandom(12)
    data = AESGCM(derive(passphrase, salt, ITERATIONS)).encrypt(
        nonce, json.dumps(secrets, sort_keys=True).encode("utf-8"), None)
    b64 = lambda b: base64.b64encode(b).decode("ascii")
    return json.dumps({"v": 1, "kdf": "pbkdf2-sha256", "iterations": ITERATIONS,
                       "salt": b64(salt), "nonce": b64(nonce), "data": b64(data)}, indent=2) + "\n"


def decrypt(text, passphrase):
    box = json.loads(text)
    d = base64.b64decode
    key = derive(passphrase, d(box["salt"]), box["iterations"])
    return json.loads(AESGCM(key).decrypt(d(box["nonce"]), d(box["data"]), None))


def main():
    passphrase = os.environ.get("SECRETS_PASSPHRASE", "").strip()
    openrouter = os.environ.get("OPEN_ROUTER_API_KEY", "").strip()
    if len(passphrase) < MIN_PASSPHRASE:
        print(f"ERROR: SECRETS_PASSPHRASE must be at least {MIN_PASSPHRASE} characters. "
              "The encrypted file is public, so a short passphrase can be guessed.")
        return 1
    if len(set(passphrase)) < 8:
        print("ERROR: SECRETS_PASSPHRASE is too repetitive to be safe.")
        return 1
    if not openrouter:
        print("ERROR: OPEN_ROUTER_API_KEY is not set.")
        return 1
    secrets = {"openrouter": openrouter}
    text = encrypt(secrets, passphrase)
    if decrypt(text, passphrase) != secrets:
        print("ERROR: the encrypted file did not decrypt back to the same keys.")
        return 1
    OUT.write_text(text, encoding="utf-8")
    print(f"Wrote {OUT.name} with {len(secrets)} key(s).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
