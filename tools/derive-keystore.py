#!/usr/bin/env python3
"""Детерминированный ключ подписи COACH из секретной фразы.

Одна и та же фраза ВСЕГДА даёт один и тот же ключ, поэтому каждая сборка подписывается
одинаково и OTA-обновления ставятся поверх старых версий. Фраза — единственный секрет:
в репозитории её нет, она лежит в GitHub Secrets (COACH_KEYSTORE_BASE64).

Использование: COACH_PASSPHRASE=... python3 tools/derive-keystore.py out.p12
Выход: PKCS12-хранилище с alias "coach", пароль хранилища = пароль ключа = фраза.
Стойкость ключа равна стойкости фразы: используй длинную фразу (4+ случайных слов).
"""
import hashlib, os, subprocess, sys, tempfile

PBKDF2_ITERS = 300_000
KEY_BITS = 2048          # два простых числа по 1024 бита
E = 65537
SMALL_PRIMES = [p for p in range(3, 300) if all(p % d for d in range(2, int(p ** 0.5) + 1))]
WITNESSES = [2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37]


def stream(seed: bytes, label: bytes, n: int) -> bytes:
    base = hashlib.pbkdf2_hmac("sha256", seed, b"COACH-KEYSTORE-V1:" + label, PBKDF2_ITERS, dklen=32)
    out, c = bytearray(), 0
    while len(out) < n:
        out += hashlib.sha256(base + c.to_bytes(4, "big")).digest()
        c += 1
    return bytes(out[:n])


def is_prime(n: int) -> bool:
    for p in SMALL_PRIMES:
        if n % p == 0:
            return n == p
    d, r = n - 1, 0
    while d % 2 == 0:
        d //= 2
        r += 1
    for a in WITNESSES:
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(r - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def prime(seed: bytes, label: bytes) -> int:
    bits = KEY_BITS // 2
    cand = int.from_bytes(stream(seed, label, bits // 8), "big") | (1 << (bits - 1)) | (1 << (bits - 2)) | 1
    while not ((cand - 1) % E != 0 and is_prime(cand)):
        cand += 2
    return cand


# ---- минимальный DER ----
def tlv(tag, body):
    n = len(body)
    if n < 0x80:
        ln = bytes([n])
    else:
        nb = n.to_bytes((n.bit_length() + 7) // 8, "big")
        ln = bytes([0x80 | len(nb)]) + nb
    return bytes([tag]) + ln + body


def dint(v):
    b = v.to_bytes((v.bit_length() + 7) // 8, "big") or b"\x00"
    if b[0] & 0x80:
        b = b"\x00" + b
    return tlv(0x02, b)


def seq(*xs):
    return tlv(0x30, b"".join(xs))


def build(seed: bytes):
    p, q = prime(seed, b"p"), prime(seed, b"q")
    if p < q:
        p, q = q, p
    n, phi = p * q, (p - 1) * (q - 1)
    d = pow(E, -1, phi)
    priv = seq(dint(0), dint(n), dint(E), dint(d), dint(p), dint(q),
               dint(d % (p - 1)), dint(d % (q - 1)), dint(pow(q, -1, p)))
    pub = seq(dint(n), dint(E))
    RSA = bytes.fromhex("06092a864886f70d010101") + b"\x05\x00"
    SHA_RSA = bytes.fromhex("06092a864886f70d01010b") + b"\x05\x00"
    spki = seq(seq(RSA), tlv(0x03, b"\x00" + pub))
    name = seq(tlv(0x31, seq(bytes.fromhex("06035504 0a".replace(" ", "")) + tlv(0x0C, b"Moba5v5"))),
               tlv(0x31, seq(bytes.fromhex("0603550403") + tlv(0x0C, b"COACH"))))
    validity = seq(tlv(0x17, b"250101000000Z"), tlv(0x17, b"491231235959Z"))
    serial = int.from_bytes(hashlib.sha256(b"COACH-CERT:" + seed).digest()[:16], "big") >> 1
    tbs = seq(tlv(0xA0, dint(2)), dint(serial), seq(SHA_RSA), name, validity, name, spki)
    digest_info = bytes.fromhex("3031300d060960864801650304020105000420") + hashlib.sha256(tbs).digest()
    em = b"\x00\x01" + b"\xff" * (256 - 3 - len(digest_info)) + b"\x00" + digest_info
    sig = pow(int.from_bytes(em, "big"), d, n).to_bytes(256, "big")
    cert = seq(tbs, seq(SHA_RSA), tlv(0x03, b"\x00" + sig))
    return priv, cert


def pem(label, der):
    import base64
    b = base64.encodebytes(der).decode()
    return f"-----BEGIN {label}-----\n{b}-----END {label}-----\n"


def main():
    if len(sys.argv) != 2:
        sys.exit("usage: derive-keystore.py OUT.p12   (passphrase in $COACH_PASSPHRASE)")
    phrase = os.environ.get("COACH_PASSPHRASE", "")
    if len(phrase) < 12:
        sys.exit("passphrase too short (min 12 chars)")
    seed = phrase.encode("utf-8")
    priv, cert = build(seed)
    out = os.path.abspath(sys.argv[1])
    with tempfile.TemporaryDirectory() as td:
        open(f"{td}/k.pem", "w").write(pem("RSA PRIVATE KEY", priv))
        open(f"{td}/c.pem", "w").write(pem("CERTIFICATE", cert))
        env = dict(os.environ, COACH_PASSPHRASE_PASSOUT=phrase)
        subprocess.run(["openssl", "pkcs12", "-export", "-in", f"{td}/c.pem", "-inkey", f"{td}/k.pem",
                        "-name", "coach", "-passout", "env:COACH_PASSPHRASE_PASSOUT", "-out", out],
                       check=True, env=env, capture_output=True)
    print(f"keystore written: {out}")


if __name__ == "__main__":
    main()
