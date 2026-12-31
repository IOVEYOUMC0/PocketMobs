"""One local test player for the temporary, uncompressed offline server in run.py."""

import io
import re
import socket
import struct
import threading
import uuid
from typing import NamedTuple


class Packets(NamedTuple):
    batch_ack: int
    keep_alive_ack: int
    loaded: int
    pong: int
    use_item: int
    batch_end: int
    disconnect: int
    keep_alive: int
    ping: int
    position: int
    known_packs: int


# Packet numbers from the server's game and configuration protocol registries.
PROTOCOLS = {
    770: Packets(9, 26, 42, 43, 63, 11, 28, 38, 54, 65, 14),
    771: Packets(10, 27, 43, 44, 64, 11, 28, 38, 54, 65, 14),
    772: Packets(10, 27, 43, 44, 64, 11, 28, 38, 54, 65, 14),
    773: Packets(10, 27, 43, 44, 64, 11, 32, 43, 59, 70, 14),
    774: Packets(10, 27, 43, 44, 64, 11, 32, 43, 59, 70, 14),
    775: Packets(11, 28, 44, 45, 67, 11, 32, 44, 61, 72, 14),
    776: Packets(11, 28, 44, 45, 67, 11, 32, 44, 61, 72, 14),
    777: Packets(11, 28, 44, 45, 67, 11, 32, 45, 62, 73, 15),
    778: Packets(11, 28, 44, 45, 67, 12, 33, 46, 63, 74, 15),
    779: Packets(11, 28, 44, 45, 67, 12, 33, 46, 63, 74, 15),
}


def varint(n):
    out = bytearray()
    if not 0 <= n < 2**31:
        raise ValueError("Expected a non-negative packet length or ID")
    while n >= 128:
        out.append((n & 127) | 128)
        n >>= 7
    out.append(n)
    return bytes(out)


def read_varint(stream):
    value = 0
    for shift in range(0, 35, 7):
        byte = stream.read(1)
        if not byte:
            raise EOFError("Local player disconnected")
        value |= (byte[0] & 127) << shift
        if byte[0] < 128:
            return value
    raise ValueError("Invalid VarInt")


def string(text):
    encoded = text.encode()
    return varint(len(encoded)) + encoded


class LocalPlayer(threading.Thread):
    def __init__(self, port, protocol, check_wire=False):
        super().__init__(daemon=True)
        self.port = port
        self.protocol = protocol
        self.packets = PROTOCOLS[protocol]
        self.sequence = 0
        self.stopping = False
        self.error = None
        self.lock = threading.Lock()
        self.check_wire = check_wire
        self.references = set()

    def check_items(self, frame):
        # Check the raw named NBT tags in the temporary server's uncompressed packets.
        # Do not retain packet bodies. A full inventory packet may also contain empty balls.
        if b"pocketmobs:pbmobdata" in frame or b"pocketmobs:mob_bytes" in frame:
            raise AssertionError("Embedded entity data sent to the local player in server mode")
        if b"pocketmobs:pbmobid" not in frame:
            return
        ids = re.findall(rb"PublicBukkitValues\x08\x00\x12pocketmobs:pbmobid\x00\x24([0-9a-f-]{36})\x00", frame)
        if len(ids) != frame.count(b"pocketmobs:pbmobid"):
            raise AssertionError("Expected the record UUID as the sole custom data entry")
        if any(name in frame for name in (b"ProbePig", b"GroundPig", b"SavedDuringFlight")):
            raise AssertionError("The captured name was sent with the reference")
        self.references.update(str(uuid.UUID(value.decode("ascii"))) for value in ids)

    def send(self, packet_id, payload=b""):
        packet = varint(packet_id) + payload
        with self.lock:
            self.connection.sendall(varint(len(packet)) + packet)

    def throw(self):
        self.sequence += 1
        self.send(self.packets.use_item, varint(0) + varint(self.sequence) + struct.pack(">ff", 0, 0))

    def run(self):
        try:
            addr = "127.0.0.1"
            with socket.create_connection((addr, self.port), timeout=60) as conn, conn.makefile("rb") as stream:
                self.connection = conn
                self.send(0, varint(self.protocol) + string(addr) + struct.pack(">H", self.port) + varint(2))
                self.send(0, string("PocketProbe") + uuid.UUID(int=16588).bytes)
                self.play(stream)
        except Exception as error:
            if not self.stopping:
                self.error = error

    def play(self, stream):
        keys = self.packets
        phase = "login"
        loaded = False
        while not self.stopping:
            length = read_varint(stream)
            if length > 8 * 1024 * 1024:
                raise ValueError("Unexpected packet size")
            frame = stream.read(length)
            if self.check_wire and phase == "game":
                self.check_items(frame)
            packet = io.BytesIO(frame)
            kind = read_varint(packet)
            if phase == "login":
                if kind != 2:
                    raise RuntimeError(f"Unexpected login response {kind}")
                self.send(3)
                phase = "config"
            elif phase == "config":
                if kind == 2:
                    raise RuntimeError("Server closed configuration")
                if kind == 4:
                    self.send(4, packet.read())
                elif kind == 5:
                    self.send(5, packet.read())
                elif kind == keys.known_packs:
                    self.send(7, varint(0))
                elif kind == 3:
                    self.send(3)
                    phase = "game"
            elif kind == keys.disconnect:
                raise RuntimeError("Unexpected player disconnect")
            elif kind == keys.keep_alive:
                self.send(keys.keep_alive_ack, packet.read())
            elif kind == keys.ping:
                self.send(keys.pong, packet.read())
            elif kind == keys.position:
                reply = varint(read_varint(packet))
                if self.protocol >= 777:
                    reply += packet.read(24)  # XYZ
                    packet.read(24)  # velocity
                    reply += packet.read(8)  # yaw and pitch
                self.send(0, reply)
                if not loaded:
                    self.send(keys.loaded)
                    loaded = True
            elif kind == keys.batch_end:
                self.send(keys.batch_ack, struct.pack(">f", 4.0))
