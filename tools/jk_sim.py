#!/usr/bin/env python3
"""Two simulated camping batteries with a JK BMS, and a camping fridge on port 36002, for development, sending the messages a real board sends.

    python3 tools/jk_sim.py                 # air con battery on port 36000 (new layout), fridge battery on 36001 (old layout)
    python3 tools/jk_sim.py --low           # the air con battery at 18 %, under the default warning limit
    python3 tools/jk_sim.py --charging      # both charging
    python3 tools/jk_sim.py --fault         # the fridge battery reports a cell voltage too low
    python3 tools/jk_sim.py --one-at-a-time # refuses a second connection, as a head unit with too few Bluetooth links would

    python3 tools/jk_sim.py --fridge-low    # the fridge on an 11.6 V supply, under the default limit

On the Android emulator, in a debug build:

    adb shell am start -n apincer.android.dashboard/.MainActivity --es screen Batteries \\
        --es batteries "'10.0.2.2:36000=Air con,10.0.2.2:36001=Fridge'" --es fridge 10.0.2.2:36002
"""

import argparse
import socketserver
import struct
import threading
import time

REQUEST = bytes.fromhex("AA5590EB")
REPLY = bytes.fromhex("55AAEB90")


def closed(body):
    """Pads a reply to 300 bytes and ends it with the sum of the others."""
    body = body.ljust(299, b"\0")
    return body + bytes([sum(body) & 0xFF])


class Pack:
    def __init__(self, cells, full_ah, percent, amps, wide, celsius, faults=0):
        self.cells, self.full, self.left = cells, full_ah * 1000, full_ah * 10 * percent
        self.amps, self.wide, self.celsius, self.faults = amps, wide, celsius, faults
        self.since = time.time()

    def status(self, count):
        now = time.time()
        self.left = min(self.full, max(0, self.left + self.amps * 1000 * (now - self.since) / 3600))
        self.since = now
        b = bytearray(299)
        b[0:6] = REPLY + bytes([2, count & 0xFF])
        volts = [3290 + 3 * (i % 3) + (12 if self.amps > 0 else 0) for i in range(self.cells)]
        struct.pack_into(f"<{self.cells}H", b, 6, *volts)
        at = 32 if self.wide else 0
        struct.pack_into("<I", b, 118 + at, sum(volts))
        struct.pack_into("<i", b, 126 + at, int(self.amps * 1000))
        struct.pack_into("<hh", b, 130 + at, int(self.celsius * 10), int(self.celsius * 10) - 6)
        if self.wide:
            struct.pack_into("<h", b, 112 + at, int(self.celsius * 10) + 40)
            struct.pack_into("<I", b, 134 + at, self.faults)
        else:
            struct.pack_into("<hH", b, 134, int(self.celsius * 10) + 40, self.faults)
        b[141 + at] = round(100 * self.left / self.full)
        struct.pack_into("<III", b, 142 + at, int(self.left), self.full, 42)
        return closed(bytes(b))

    def about(self):
        model, hardware, software = (b"JK-SIM-8S", b"19A", b"19.27") if self.wide else (b"JK-SIM-4S", b"10.XW", b"10.07")
        return closed(REPLY + b"\x03\x00" + model.ljust(16, b"\0") + hardware.ljust(8, b"\0") + software.ljust(8, b"\0"))


one_link = threading.Lock()


def handler(pack, single):
    class Board(socketserver.BaseRequestHandler):
        def handle(self):
            if single and not one_link.acquire(blocking=False):
                return
            try:
                self.talk()
            except OSError:
                pass
            finally:
                if single:
                    one_link.release()

        def talk(self):
            asked, count, held = False, 0, b""
            self.request.settimeout(1)
            while True:
                try:
                    got = self.request.recv(64)
                    if not got:
                        return
                    held += got
                except TimeoutError:
                    pass
                while len(held) >= 20:
                    request, held = held[:20], held[20:]
                    assert request[:4] == REQUEST and request[19] == sum(request[:19]) & 0xFF and request[5:19] == bytes(14), request.hex()
                    if request[4] == 0x97:
                        self.send(pack.about())
                    elif request[4] == 0x96:
                        asked = True
                    else:
                        raise AssertionError(f"not a read request: {request.hex()}")
                if asked:
                    count += 1
                    self.send(pack.status(count))

        def send(self, reply):
            for i in range(0, 300, 20):
                self.request.sendall(reply[i:i + 20])

    return Board


class FridgeLink(socketserver.BaseRequestHandler):
    """Answers the state request like an Alpicool fridge, and refuses anything that would change a setting."""
    volts = 12.7

    def handle(self):
        while got := self.request.recv(64):
            assert got == bytes.fromhex("FEFE03010200"), f"not the state request: {got.hex()}"
            data = bytearray(18)
            data[1], data[2], data[4], data[14], data[15] = 1, 1, 4, 5, 90
            data[16], data[17] = divmod(round(self.volts * 10), 10)
            reply = bytes.fromhex("FEFE1501") + data
            reply += struct.pack(">H", sum(reply) & 0xFFFF)
            # In two pieces, as Bluetooth delivers it.
            self.request.sendall(reply[:20])
            self.request.sendall(reply[20:])


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for flag in ("--low", "--charging", "--fault", "--one-at-a-time", "--fridge-low"):
        p.add_argument(flag, action="store_true")
    a = p.parse_args()
    aircon = Pack(8, 314, 18 if a.low else 68, 40 if a.charging else -23, wide=True, celsius=31)
    fridge = Pack(4, 100, 81, 12 if a.charging else -3.4, wide=False, celsius=29, faults=1 << 11 if a.fault else 0)
    for port, pack in ((36000, aircon), (36001, fridge)):
        server = Server(("127.0.0.1", port), handler(pack, a.one_at_a_time))
        threading.Thread(target=server.serve_forever, daemon=True).start()
    if a.fridge_low:
        FridgeLink.volts = 11.6
    threading.Thread(target=Server(("127.0.0.1", 36002), FridgeLink).serve_forever, daemon=True).start()
    print("Batteries on ports 36000 and 36001, fridge on 36002", flush=True)
    threading.Event().wait()
