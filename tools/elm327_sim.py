#!/usr/bin/env python3
"""A network ELM327 for development: a van that drives in a slow loop, so live values change.

    python3 tools/elm327_sim.py                     # CAN, on port 35000
    python3 tools/elm327_sim.py --kline             # ISO 14230 K-line, three codes per mode 03 line
    python3 tools/elm327_sim.py --ignition-off 20   # UNABLE TO CONNECT for the first 20 seconds
    python3 tools/elm327_sim.py --late 0.1          # one reply in ten arrives after the app's 2 s timeout
    python3 tools/elm327_sim.py --engine-off        # ignition on, engine stopped, as the H-1 answered on 2026-11-21
    python3 tools/elm327_sim.py --h1                # the H-1's own supported list, read with the engine running on 2026-11-21,
                                                    # and answers to the Hyundai readings test: the H-1's own 21A0, the rest
                                                    # Sorento-shaped

The Android emulator reaches it at 10.0.2.2:35000. Stop it with Ctrl+C to test Lost; start it again to test reconnect.
"""

import argparse
import math
import random
import socketserver
import time

# Everything the app asks for except intake temperature (0F), so the app shows one reading as not reported. --intake adds it.
SUPPORTED = (0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D)
H1 = (0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1C, 0x1F, 0x21, 0x23, 0x2C, 0x2D, 0x30, 0x31, 0x33, 0x41, 0x42, 0x46, 0x49)
CODES = ("0133", "0134", "0135", "0136")  # P0133 to P0136: four codes, so CAN needs two frames.

# The Hyundai readings test's requests that --h1 answers, by header and command: the reply length after the response
# code and the echoed PID or DID, and the value bytes at the offsets the Kia Sorento signal definitions give (OBDb).
# The raw Sorento captures were not kept, so the other bytes are zero. 7E1 21A0, 21A1 and 7E0 2101 are the H-1's own
# replies instead (H1_21A0, H1_21A1, H1_2101), 21A2 to 21A5 answer "not supported", and every other 21 or 22 request
# gets NO DATA.
MANUFACTURER = {
    ("7E0", "2107"): (102, {12: 0x02}),  # injected quantity
    ("7C6", "22B002"): (10, {4: 0x34}),  # fuel level, value / 2: 26 L
}
NOT_SUPPORTED = {("7E1", "21A%d" % n) for n in range(2, 6)}

# The H-1 gearbox's whole 21A0 reply from run 1 (tasks/probe-2026-11-22.md), engine off. Byte 40 (counting the 61) was
# 31 C and byte 41 33 C. Byte 41 is the ATF candidate and neither is coolant (tasks/probe-2026-12-23.md).
H1_21A0 = bytes.fromhex("61A0FFFFFF02" + "00" * 14 + "08000032000014" "FF0068650068FF" "00680000320C47" "49000000000009" "0000C03F0044")
assert len(H1_21A0) == 54 and H1_21A0[40] == 0x47 and H1_21A0[41] == 0x49

# The H-1's 7E1 21A1 and 7E0 2101 replies with the engine idling (tasks/probe-2026-12-07.md, run B), for the drive recorder.
H1_21A1 = bytes.fromhex("61A11F00000001C0C02300")
H1_2101 = bytes.fromhex("6101FFFF7F1F" "002500237C4969" "680180261300FF" "2BAE000B000000" "47B168FF300400" "0025")
assert len(H1_21A1) == 11 and len(H1_2101) == 36 and H1_2101[11] == 0x49


def mask(pids, base):
    """The bitmap PID `base` answers with, flagging the next range's request when any PID lies beyond this one."""
    m = 0
    for p in pids:
        if base < p <= base + 32:
            m |= 1 << (base + 32 - p)
    if any(p > base + 32 for p in pids):
        m |= 1
    return m.to_bytes(4, "big")


class Van:
    def __init__(self, args):
        self.args = args
        self.start = time.monotonic()

    def coolant(self):
        return int(min(90, 20 + time.monotonic() - self.start))

    def gearbox(self):
        """The H-1's 21A0 reply with bytes 40 and 41 rising from run 1's 31 C and 33 C, 1 C every 30 s and 20 s."""
        data = bytearray(H1_21A0)
        data[40] = int(min(90, 31 + (time.monotonic() - self.start) / 30)) + 40
        data[41] = int(min(90, 33 + (time.monotonic() - self.start) / 20)) + 40
        return bytes(data)

    def pid(self, p):
        t = time.monotonic() - self.start
        speed = 0 if self.args.parked or self.args.engine_off else max(0, 60 + 40 * math.sin(t / 20))
        rpm = 0 if self.args.engine_off else 800 + speed * 30
        supported = H1 if self.args.h1 else SUPPORTED + ((0x0F,) if self.args.intake else ())
        if self.args.extra_sensors:
            supported += (0x10, 0x2F, 0x5C, 0x5E)
        values = {base: mask(supported, base) for base in range(0, 0xA0, 0x20) if base == 0 or any(p > base for p in supported)}
        values.update({
            0x01: bytes([0x80 | len(CODES), 0x07, 0xE5, 0x00]),
            0x04: bytes([255 if self.args.engine_off else int(min(255, 40 + speed))]),
            0x05: bytes([self.coolant() + 40]),
            0x0B: bytes([int(100 + speed)]),
            0x0C: int(rpm * 4).to_bytes(2, "big"),
            0x0D: bytes([int(speed)]),
        })
        if self.args.intake or self.args.h1:
            values[0x0F] = bytes([34 + 40])
        if self.args.h1:
            values[0x10] = int((10 + speed / 4) * 100).to_bytes(2, "big")
            values[0x23] = (0 if self.args.engine_off else int(3250 + speed * 100)).to_bytes(2, "big")
            values[0x33] = bytes([100])
            values[0x42] = (12_500 if self.args.engine_off else 13_800).to_bytes(2, "big")
            values[0x46] = bytes([31 + 40])
        if self.args.extra_sensors:
            values.update({0x10: bytes([4, 226]), 0x2F: bytes([153]), 0x5C: bytes([127]),
                           0x5E: bytes([0, 0 if self.args.engine_off else 24])})
        return values.get(p)

    def ignition_on(self):
        return time.monotonic() - self.start >= self.args.ignition_off


class Adapter(socketserver.StreamRequestHandler):
    def setup(self):
        super().setup()
        self.defaults()

    def defaults(self):
        # Header, receive filter and headers-on are kept per connection, so a test that does not restore them shows.
        self.echo, self.spaces, self.searched = True, True, False
        self.header, self.filter, self.headers = "7DF", None, False

    def handle(self):
        print("app connected")
        buf = b""
        while True:
            chunk = self.request.recv(256)
            if not chunk:
                print("app disconnected")
                return
            buf += chunk
            while b"\r" in buf:
                line, buf = buf.split(b"\r", 1)
                command = line.decode("ascii", "replace").strip().upper().replace(" ", "")
                if command:
                    self.reply(command)

    def hex(self, data):
        text = data.hex().upper()
        return " ".join(text[i:i + 2] for i in range(0, len(text), 2)) if self.spaces else text

    def answer(self, command):
        if command == "ATZ":
            self.defaults()
            return ["", "ELM327 v1.5"]
        if command.startswith("ATSH"):
            self.header = command[4:]
            return ["OK"]
        if command.startswith("ATCRA"):
            self.filter = command[5:] or None
            return ["OK"]
        if command in ("ATH0", "ATH1"):
            self.headers = command == "ATH1"
            return ["OK"]
        if command == "ATE0":
            self.echo = False
            return ["OK"]
        if command == "ATS0":
            self.spaces = False
            return ["OK"]
        if command == "ATRV":
            return ["%.1fV" % (13.8 + random.uniform(-0.2, 0.2))]
        if command == "ATDPN":
            return ["A5" if self.server.args.kline else "A6"]
        if command == "ATDP":
            return ["AUTO, ISO 14230-4 (KWP FAST)" if self.server.args.kline else "AUTO, ISO 15765-4 (CAN 11/500)"]
        if command.startswith("AT"):
            return ["OK"]
        van = self.server.van
        if not van.ignition_on():
            return ["SEARCHING...", "UNABLE TO CONNECT"]
        prefix = []
        if not self.searched:
            self.searched = True
            prefix = ["BUS INIT: ...OK"] if self.server.args.kline else ["SEARCHING..."]
        if self.server.args.h1 and command[:2] in ("21", "22"):
            return prefix + self.manufacturer(command)
        # Only the broadcast header with no receive filter reaches the engine, so a missing restore shows as NO DATA.
        if self.header != "7DF" or self.filter is not None:
            return prefix + ["NO DATA"]
        if command == "03":
            return prefix + self.codes()
        if len(command) == 4 and command.startswith("01"):
            p = int(command[2:], 16)
            data = van.pid(p)
            if not data:
                return prefix + ["NO DATA"]
            if not self.headers:
                return prefix + [self.hex(bytes([0x41, p]) + data)]
            # With headers on, each controller that answers prints its own line; the gearbox (7E9) reports only PID 01.
            lines = [self.framed("7E8", bytes([0x41, p]) + data)]
            if p == 0x00:
                lines.append(self.framed("7E9", bytes([0x41, 0x00, 0x80, 0x00, 0x00, 0x00])))
            return prefix + lines
        return ["?"]

    def framed(self, sender, message):
        """A single-frame reply as the adapter prints it with headers on: the sender, the length byte, the message."""
        return sender + (" " if self.spaces else "") + self.hex(bytes([len(message)]) + message)

    def manufacturer(self, command):
        # The van's controllers take a moment to answer, long enough to stop the simulator in the middle of a test.
        time.sleep(0.4)
        # The cluster answers on 7CE, which the adapter filters out until ATCRA7CE.
        if self.header == "7C6" and self.filter != "7CE":
            return ["NO DATA"]
        if (self.header, command) == ("7E1", "21A0"):
            return self.multi(self.server.van.gearbox())
        if (self.header, command) == ("7E1", "21A1"):
            return self.multi(H1_21A1)
        if (self.header, command) == ("7E0", "2101"):
            return self.multi(H1_2101)
        if (self.header, command) in NOT_SUPPORTED:
            return self.multi(bytes([0x7F, 0x21, 0x12]))
        known = MANUFACTURER.get((self.header, command))
        if not known:
            return ["NO DATA"]
        size, values = known
        data = bytearray(size)
        for offset, value in values.items():
            data[offset] = value
        return self.multi(bytes([0x40 + int(command[:2], 16)]) + bytes.fromhex(command[2:]) + bytes(data))

    def multi(self, payload):
        """A reply as the adapter prints it with CAN auto-formatting on and headers off: one line, or a byte count then numbered frames."""
        if len(payload) <= 7:
            return [self.hex(payload)]
        frames = ["%03X" % len(payload)]
        chunks = [payload[:6]] + [payload[i:i + 7] for i in range(6, len(payload), 7)]
        for n, chunk in enumerate(chunks):
            frames.append("%X:%s%s" % (n % 16, " " if self.spaces else "", self.hex(chunk.ljust(7 if n else 6, b"\x00"))))
        return frames

    def codes(self):
        raw = [bytes.fromhex(c) for c in CODES]
        if self.server.args.kline:
            lines = []
            for i in range(0, len(raw), 3):
                group = (raw[i:i + 3] + [b"\x00\x00"] * 3)[:3]
                lines.append(self.hex(b"\x43" + b"".join(group)))
            return lines
        return self.multi(bytes([0x43, len(raw)]) + b"".join(raw))

    def reply(self, command):
        echo = self.echo
        lines = self.answer(command)
        if echo:
            lines = [command] + lines
        if random.random() < self.server.args.late:
            time.sleep(2.5)
        self.wfile.write(("\r".join(lines) + "\r\r>").encode("ascii"))


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--port", type=int, default=35000)
    parser.add_argument("--kline", action="store_true", help="answer as ISO 14230 K-line instead of CAN")
    parser.add_argument("--ignition-off", type=float, default=0, metavar="SECONDS")
    parser.add_argument("--parked", action="store_true", help="report 0 km/h, so the stopped-only screens open")
    parser.add_argument("--engine-off", action="store_true", help="ignition on, engine stopped: 0 km/h, 0 rpm, 100 %% load, as the H-1 reported")
    parser.add_argument("--intake", action="store_true", help="also report intake air temperature (0F)")
    parser.add_argument("--h1", action="store_true", help="report the H-1's supported list, including airflow (10), air pressure (33) and outside air (46)")
    parser.add_argument("--extra-sensors", action="store_true", help="add simulated oil, fuel level/rate and MAF readings")
    parser.add_argument("--late", type=float, default=0, metavar="FRACTION", help="share of replies sent 2.5 s late")
    args = parser.parse_args()
    socketserver.TCPServer.allow_reuse_address = True
    with socketserver.TCPServer(("0.0.0.0", args.port), Adapter) as server:
        server.args, server.van = args, Van(args)
        print("ELM327 simulator on port %d (%s)" % (args.port, "K-line" if args.kline else "CAN"))
        server.serve_forever()


if __name__ == "__main__":
    main()
