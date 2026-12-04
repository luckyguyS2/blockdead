"""작은 RCON 클라이언트. 사용: python3 rcon.py 명령..."""
import socket, struct, sys, time

def packet(sock, rid, kind, body):
    data = struct.pack('<ii', rid, kind) + body.encode('utf-8') + b'\x00\x00'
    sock.sendall(struct.pack('<i', len(data)) + data)

def read(sock):
    size = struct.unpack('<i', recv(sock, 4))[0]
    data = recv(sock, size)
    return data[8:-2].decode('utf-8', 'replace')

def recv(sock, n):
    out = b''
    while len(out) < n:
        chunk = sock.recv(n - len(out))
        if not chunk:
            raise ConnectionError('끊김')
        out += chunk
    return out

sock = socket.create_connection(('127.0.0.1', 25575), timeout=600)
packet(sock, 1, 3, 'smoke')
read(sock)
for cmd in sys.argv[1:]:
    packet(sock, 2, 2, cmd)
    print('>', cmd)
    print(read(sock))
