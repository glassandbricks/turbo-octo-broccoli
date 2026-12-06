"""Mock adbd for testing AdbClient. First signature is always rejected (unknown key),
then the public key is accepted. Verifies signature against the decoded adb-format key."""
import base64, os, socket, struct, sys, threading
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, utils, rsa

CNXN, AUTH, OPEN, OKAY, CLSE, WRTE = (struct.unpack('<I', c)[0] for c in (b'CNXN', b'AUTH', b'OPEN', b'OKAY', b'CLSE', b'WRTE'))

def recvn(c, n):
    b = b''
    while len(b) < n:
        d = c.recv(n - len(b))
        if not d: raise EOFError
        b += d
    return b

def read(c):
    cmd, a0, a1, ln, ck, mg = struct.unpack('<6I', recvn(c, 24))
    assert mg == cmd ^ 0xffffffff, 'magic'
    data = recvn(c, ln)
    assert ck == sum(data) & 0xffffffff, 'checksum'
    return cmd, a0, a1, data

def send(c, cmd, a0, a1, data=b''):
    c.sendall(struct.pack('<6I', cmd, a0, a1, len(data), sum(data) & 0xffffffff, cmd ^ 0xffffffff) + data)

def decode_key(blob):
    raw = base64.b64decode(blob.split(b' ')[0])
    words, n0inv = struct.unpack('<II', raw[:8])
    n = int.from_bytes(raw[8:8 + words * 4], 'little')
    rr = int.from_bytes(raw[8 + words * 4:8 + words * 8], 'little')
    e = struct.unpack('<I', raw[8 + words * 8:])[0]
    assert words == 64 and e == 65537
    assert (n * n0inv + 1) % (1 << 32) == 0, 'n0inv wrong'
    assert rr == pow(2, 4096, n), 'rr wrong'
    return rsa.RSAPublicNumbers(e, n).public_key()

KNOWN = {}
def serve(c, log):
    cmd, *_ = read(c); assert cmd == CNXN
    token = os.urandom(20)
    send(c, AUTH, 1, 0, token)
    cmd, a0, a1, data = read(c); assert cmd == AUTH and a0 == 2
    ok = False
    for pub in KNOWN.values():
        try:
            pub.verify(data, token, padding.PKCS1v15(), utils.Prehashed(hashes.SHA1())); ok = True
        except Exception: pass
    if ok:
        log.append('signature-valid')
    else:
        log.append('unknown-key')
        send(c, AUTH, 1, 0, os.urandom(20))
        cmd, a0, a1, data = read(c); assert cmd == AUTH and a0 == 3
        blob = data.rstrip(b'\0')
        KNOWN['k'] = decode_key(blob); log.append('pubkey:' + blob.split(b' ', 1)[1].decode())
    send(c, CNXN, 0x01000000, 4096, b'device::\0')
    rid = 100
    while True:
        try: cmd, a0, a1, data = read(c)
        except EOFError: return
        if cmd == OPEN:
            svc = data.rstrip(b'\0').decode(); log.append(svc)
            send(c, OKAY, rid, a0)
            out = ('ran: ' + svc[6:] + '\n').encode()
            send(c, WRTE, rid, a0, out[:4]); assert read(c)[0] == OKAY
            send(c, WRTE, rid, a0, out[4:]); assert read(c)[0] == OKAY
            send(c, CLSE, rid, a0); rid += 1

if __name__ == '__main__':
    srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(('127.0.0.1', int(sys.argv[1]))); srv.listen(2)
    print('ready', flush=True)
    log = []
    for _ in range(2):
        c, _a = srv.accept()
        try: serve(c, log)
        except Exception as e: log.append('ERR ' + repr(e))
    print('LOG', log, flush=True)
