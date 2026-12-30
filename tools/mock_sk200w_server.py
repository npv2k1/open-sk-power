#!/usr/bin/env python3
"""
Standalone mock Sinilink XY-SK200W UDP Modbus RTU server (Python 3 stdlib only).

Use this to test open-sk-power on an Android emulator (10.0.2.2:1024) or on a
device in the same LAN before connecting to real hardware.

Example:
  python3 tools/mock_sk200w_server.py --host 0.0.0.0 --port 1024 --load-ohms 10
  python3 tools/mock_sk200w_server.py --self-test
"""

from __future__ import annotations

import argparse
import json
import math
import socket
import struct
import sys
import threading
import time
from typing import Dict, Optional

SAMPLE_STATUS_RESPONSE_HEX = (
    "01033c019d238c019d0000000007d50000000000000000000000260010016f22b8"
    "000000000000000100000005000059570092000100060000000000010001c461"
)

REG_V_SET = 0x0000
REG_I_SET = 0x0001
REG_V_OUT = 0x0002
REG_I_OUT = 0x0003
REG_POWER = 0x0004
REG_V_IN = 0x0005
REG_TEMP_INT = 0x000D
REG_PROTECT = 0x0010
REG_CV_CC = 0x0011
REG_OUTPUT_ENABLE = 0x0012
REG_MEMORY_GROUP = 0x001D

REG_MPPT_ENABLE = 0x001F
REG_MPPT_FACTOR = 0x0020
REG_LEGACY_BTF = 0x0021
REG_CP_ENABLE = 0x0022
REG_CP_POWER = 0x0023
REG_BCH_ENABLE = 0x0029
REG_BCH_THRESHOLD = 0x002A
REG_BTF_ENABLE = 0x002B
REG_BTF_CUTOFF = 0x002C
REG_CLOF_ENABLE = 0x002D


def crc16_modbus(data: bytes) -> int:
    crc = 0xFFFF
    for b in data:
        crc ^= b
        for _ in range(8):
            if crc & 1:
                crc = (crc >> 1) ^ 0xA001
            else:
                crc >>= 1
    return crc & 0xFFFF


def append_crc(payload: bytes) -> bytes:
    crc = crc16_modbus(payload)
    return payload + struct.pack("<H", crc)


def verify_crc(frame: bytes) -> bool:
    if len(frame) < 4:
        return False
    expected = crc16_modbus(frame[:-2])
    actual = struct.unpack("<H", frame[-2:])[0]
    return expected == actual


class MockSk200wState:
    def __init__(self, slave_id: int = 1, load_ohms: Optional[float] = None) -> None:
        self.lock = threading.Lock()
        self.slave_id = slave_id
        self.load_ohms = load_ohms
        self.regs: Dict[int, int] = {}

        # Fault injection knobs
        self.drop_next = 0
        self.delay_ms = 0
        self.corrupt_next_crc = 0
        self.json_before_reply = 0
        self.apply_but_drop_reply = 0
        self.clamp_max: Dict[int, int] = {}

        self._init_defaults()

    def _init_defaults(self) -> None:
        sample = bytes.fromhex(SAMPLE_STATUS_RESPONSE_HEX)
        for i in range(30):
            self.regs[i] = struct.unpack(">H", sample[3 + i * 2 : 5 + i * 2])[0]

        self.regs[REG_MPPT_ENABLE] = 0
        self.regs[REG_MPPT_FACTOR] = 80
        self.regs[REG_LEGACY_BTF] = 100
        self.regs[REG_CP_ENABLE] = 0
        self.regs[REG_CP_POWER] = 500
        self.regs[REG_BCH_ENABLE] = 0
        self.regs[REG_BCH_THRESHOLD] = 1200
        self.regs[REG_BTF_ENABLE] = 0
        self.regs[REG_BTF_CUTOFF] = 150
        self.regs[REG_CLOF_ENABLE] = 1

        for g in range(10):
            base = 0x50 + g * 0x10
            self.regs[base + 0] = self.regs[REG_V_SET] if g == 1 else 1200
            self.regs[base + 1] = self.regs[REG_I_SET] if g == 1 else 3000
            self.regs[base + 2] = 1800   # LVP 18.00 V
            self.regs[base + 3] = 4100   # OVP 41.00 V
            self.regs[base + 4] = 9200   # OCP 9.200 A
            self.regs[base + 5] = 2000   # OPP 200.0 W
            self.regs[base + 6] = 0      # OHP H
            self.regs[base + 7] = 0      # OHP M
            self.regs[base + 8] = 0      # OAH L
            self.regs[base + 9] = 0      # OAH H
            self.regs[base + 10] = 0     # OWH L
            self.regs[base + 11] = 0     # OWH H
            self.regs[base + 12] = 95    # OTP 95 C
            self.regs[base + 13] = 0     # power-on output OFF
            self.regs[base + 14] = 110   # ETP raw
        self._update_simulation_locked()

    def _trip_locked(self, code: int) -> None:
        self.regs[REG_PROTECT] = code
        self.regs[REG_OUTPUT_ENABLE] = 0
        self.regs[REG_V_OUT] = 0
        self.regs[REG_I_OUT] = 0
        self.regs[REG_POWER] = 0
        self.regs[REG_CV_CC] = 0

    def _update_simulation_locked(self) -> None:
        out_on = self.regs.get(REG_OUTPUT_ENABLE, 0) != 0
        v_set = self.regs.get(REG_V_SET, 0) / 100.0
        i_set = self.regs.get(REG_I_SET, 0) / 1000.0
        v_in = self.regs.get(REG_V_IN, 0) / 100.0
        grp = max(0, min(9, self.regs.get(REG_MEMORY_GROUP, 0)))
        base = 0x50 + grp * 0x10
        lvp = self.regs.get(base + 2, 0) / 100.0
        ovp = self.regs.get(base + 3, 0) / 100.0
        ocp = self.regs.get(base + 4, 0) / 1000.0
        opp = self.regs.get(base + 5, 0) / 10.0
        otp = self.regs.get(base + 12, 0)
        t_in = struct.unpack(">h", struct.pack(">H", self.regs.get(REG_TEMP_INT, 0)))[0] / 10.0

        if out_on:
            if lvp > 0 and v_in < lvp:
                self._trip_locked(4); return
            if ovp > 0 and v_set > ovp:
                self._trip_locked(1); return
            if otp > 0 and t_in > otp:
                self._trip_locked(7); return

        if not out_on:
            self.regs[REG_V_OUT] = 0
            self.regs[REG_I_OUT] = 0
            self.regs[REG_POWER] = 0
            self.regs[REG_CV_CC] = 0
            return

        r = self.load_ohms
        if r is None or r <= 0:
            self.regs[REG_V_OUT] = round(v_set * 100)
            self.regs[REG_I_OUT] = 0
            self.regs[REG_POWER] = 0
            self.regs[REG_CV_CC] = 0
            return

        v_lim = v_set
        if self.regs.get(REG_CP_ENABLE, 0) != 0 and self.regs.get(REG_CP_POWER, 0) > 0:
            cp_w = self.regs[REG_CP_POWER] / 10.0
            v_lim = min(v_lim, math.sqrt(cp_w * r))

        i_at_v = v_lim / r
        is_cc = i_at_v > i_set
        i_out = i_set if is_cc else i_at_v
        v_out = i_set * r if is_cc else v_lim
        p_out = v_out * i_out

        if ovp > 0 and v_out > ovp:
            self._trip_locked(1); return
        if ocp > 0 and i_out > ocp:
            self._trip_locked(2); return
        if opp > 0 and p_out > opp:
            self._trip_locked(3); return

        self.regs[REG_V_OUT] = round(v_out * 100)
        self.regs[REG_I_OUT] = round(i_out * 1000)
        self.regs[REG_POWER] = round(p_out * 100)
        self.regs[REG_CV_CC] = 1 if is_cc else 0

    def _apply_write_locked(self, addr: int, value: int) -> None:
        if addr == REG_PROTECT:
            if value == 0:
                self.regs[addr] = 0
            return
        max_val = self.clamp_max.get(addr)
        if max_val is not None and value > max_val:
            value = max_val
        self.regs[addr] = value & 0xFFFF
        grp = max(0, min(9, self.regs.get(REG_MEMORY_GROUP, 0)))
        base = 0x50 + grp * 0x10
        if addr == REG_V_SET:
            self.regs[base + 0] = value & 0xFFFF
        elif addr == REG_I_SET:
            self.regs[base + 1] = value & 0xFFFF
        elif addr == REG_MEMORY_GROUP:
            t_grp = max(0, min(9, value))
            t_base = 0x50 + t_grp * 0x10
            self.regs[REG_V_SET] = self.regs.get(t_base + 0, 0)
            self.regs[REG_I_SET] = self.regs.get(t_base + 1, 0)
            if self.regs.get(REG_CLOF_ENABLE, 0) != 0:
                self.regs[REG_OUTPUT_ENABLE] = 0

    def process_frame(self, frame: bytes) -> tuple[list[bytes], bool]:
        """Returns (packets_to_send, had_delay)."""
        if len(frame) < 4 or not verify_crc(frame):
            return ([], False)
        slave = frame[0]
        if slave != self.slave_id:
            return ([], False)
        func = frame[1]

        with self.lock:
            if self.drop_next > 0:
                self.drop_next -= 1
                return ([], False)
            delay_ms = self.delay_ms

            out_packets: list[bytes] = []
            if self.json_before_reply > 0:
                self.json_before_reply -= 1
                push = json.dumps({"method": "pw_return", "params": {"mock": True}}).encode("utf-8")
                out_packets.append(push)

            reply: Optional[bytes] = None
            if func == 0x03 and len(frame) == 8:
                start, count = struct.unpack(">HH", frame[2:6])
                if 1 <= count <= 125:
                    self._update_simulation_locked()
                    payload = bytearray([self.slave_id, 0x03, count * 2])
                    for i in range(count):
                        payload.extend(struct.pack(">H", self.regs.get(start + i, 0)))
                    reply = append_crc(bytes(payload))
                else:
                    reply = append_crc(bytes([self.slave_id, 0x83, 0x03]))
            elif func == 0x06 and len(frame) == 8:
                addr, value = struct.unpack(">HH", frame[2:6])
                self._apply_write_locked(addr, value)
                self._update_simulation_locked()
                if self.apply_but_drop_reply > 0:
                    self.apply_but_drop_reply -= 1
                    return (out_packets, delay_ms > 0)
                reply = frame[:8]
            elif func == 0x10 and len(frame) >= 9:
                start, count, byte_count = struct.unpack(">HHB", frame[2:7])
                if byte_count == count * 2 and len(frame) == 9 + byte_count:
                    for i in range(count):
                        val = struct.unpack(">H", frame[7 + i * 2 : 9 + i * 2])[0]
                        self._apply_write_locked(start + i, val)
                    self._update_simulation_locked()
                    if self.apply_but_drop_reply > 0:
                        self.apply_but_drop_reply -= 1
                        return (out_packets, delay_ms > 0)
                    reply = append_crc(struct.pack(">BBHH", self.slave_id, 0x10, start, count))
                else:
                    reply = append_crc(bytes([self.slave_id, 0x90, 0x03]))
            else:
                reply = append_crc(bytes([self.slave_id, func | 0x80, 0x01]))

            if reply is not None:
                if self.corrupt_next_crc > 0:
                    self.corrupt_next_crc -= 1
                    b = bytearray(reply)
                    b[-1] ^= 0xFF
                    reply = bytes(b)
                out_packets.append(reply)
            return (out_packets, delay_ms > 0)

    def summary(self) -> str:
        with self.lock:
            self._update_simulation_locked()
            return (
                f"VSET={self.regs[REG_V_SET]/100:.2f}V "
                f"ISET={self.regs[REG_I_SET]/1000:.3f}A "
                f"VOUT={self.regs[REG_V_OUT]/100:.2f}V "
                f"IOUT={self.regs[REG_I_OUT]/1000:.3f}A "
                f"P={self.regs[REG_POWER]/100:.2f}W "
                f"VIN={self.regs[REG_V_IN]/100:.2f}V "
                f"MODE={'CC' if self.regs[REG_CV_CC] else 'CV'} "
                f"OUT={'ON' if self.regs[REG_OUTPUT_ENABLE] else 'OFF'} "
                f"PROT={self.regs[REG_PROTECT]} "
                f"GRP=M{self.regs[REG_MEMORY_GROUP]} "
                f"LOAD={self.load_ohms}"
            )


def run_self_test() -> int:
    state = MockSk200wState(slave_id=1, load_ohms=1.0)
    # 1. Sample read 30 regs
    req = bytes.fromhex("01030000001ec5c2")
    pkts, _ = state.process_frame(req)
    assert len(pkts) == 1 and verify_crc(pkts[0]), "Sample read failed"
    assert pkts[0][2] == 60, "Expected 60 bytes"

    # 2. Resistive load CV->CC switch (Vset=4.13V, R=1 Ohm -> 4.13A CV; set I=2.0A -> CC)
    w_i = append_crc(struct.pack(">BBHH", 1, 0x06, REG_I_SET, 2000))
    pkts, _ = state.process_frame(w_i)
    assert pkts[0] == w_i, "Write single echo mismatch"
    pkts, _ = state.process_frame(req)
    v_out = struct.unpack(">H", pkts[0][7:9])[0] / 100.0
    i_out = struct.unpack(">H", pkts[0][9:11])[0] / 1000.0
    mode = struct.unpack(">H", pkts[0][3 + 17 * 2 : 5 + 17 * 2])[0]
    assert abs(v_out - 2.0) < 0.01 and abs(i_out - 2.0) < 0.01 and mode == 1, f"CC check failed: {v_out}V {i_out}A mode={mode}"

    # 3. JSON push before reply
    state.json_before_reply = 1
    pkts, _ = state.process_frame(req)
    assert len(pkts) == 2 and pkts[0].startswith(b"{") and verify_crc(pkts[1]), "JSON inject failed"

    # 4. FC 0x10 write multiple
    w_m = append_crc(struct.pack(">BBHHBHH", 1, 0x10, 0x60, 2, 4, 1200, 1500))
    pkts, _ = state.process_frame(w_m)
    assert len(pkts) == 1 and verify_crc(pkts[0]) and pkts[0][1] == 0x10, "FC 0x10 failed"

    print("mock_sk200w_server self-test: PASS")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Mock Sinilink XY-SK200W Modbus RTU over UDP server")
    parser.add_argument("--host", default="0.0.0.0", help="Bind host (default: 0.0.0.0)")
    parser.add_argument("--port", type=int, default=1024, help="Bind UDP port (default: 1024)")
    parser.add_argument("--slave", type=int, default=1, help="Modbus slave ID (default: 1)")
    parser.add_argument("--load-ohms", type=float, default=None, help="Optional resistive load in Ohms")
    parser.add_argument("--delay-ms", type=int, default=0, help="Artificial reply delay in ms")
    parser.add_argument("--json-push", action="store_true", help="Push a JSON packet before the first reply")
    parser.add_argument("--self-test", action="store_true", help="Run built-in protocol self-test and exit")
    args = parser.parse_args()

    if args.self_test:
        return run_self_test()

    state = MockSk200wState(slave_id=args.slave, load_ohms=args.load_ohms)
    state.delay_ms = max(0, args.delay_ms)
    if args.json_push:
        state.json_before_reply = 1

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.bind((args.host, args.port))
    print(f"Mock SK200W UDP server listening on {args.host}:{args.port} (slave={args.slave})")
    print(state.summary())
    print("Commands: status, load <ohms|none>, vin <V>, trip <code|none>, json, drop <n>, delay <ms>, clamp <addr_hex> <max>, quit")

    def serve() -> None:
        while True:
            try:
                data, addr = sock.recvfrom(2048)
            except OSError:
                break
            pkts, delayed = state.process_frame(data)
            if delayed and state.delay_ms > 0:
                time.sleep(state.delay_ms / 1000.0)
            for p in pkts:
                sock.sendto(p, addr)

    t = threading.Thread(target=serve, daemon=True)
    t.start()

    try:
        while True:
            line = sys.stdin.readline()
            if not line:
                time.sleep(0.5)
                continue
            parts = line.strip().split()
            if not parts:
                continue
            cmd = parts[0].lower()
            if cmd in ("quit", "exit"):
                break
            elif cmd == "status":
                print(state.summary())
            elif cmd == "load" and len(parts) == 2:
                with state.lock:
                    state.load_ohms = None if parts[1].lower() == "none" else float(parts[1])
                print(state.summary())
            elif cmd == "vin" and len(parts) == 2:
                with state.lock:
                    state.regs[REG_V_IN] = round(float(parts[1]) * 100)
                print(state.summary())
            elif cmd == "trip" and len(parts) == 2:
                with state.lock:
                    if parts[1].lower() == "none":
                        state.regs[REG_PROTECT] = 0
                    else:
                        state._trip_locked(int(parts[1]))
                print(state.summary())
            elif cmd == "json":
                with state.lock:
                    state.json_before_reply += 1
                print("Queued 1 JSON push before next reply")
            elif cmd == "drop" and len(parts) == 2:
                with state.lock:
                    state.drop_next = int(parts[1])
                print(f"Will drop next {state.drop_next} request(s)")
            elif cmd == "delay" and len(parts) == 2:
                with state.lock:
                    state.delay_ms = int(parts[1])
                print(f"Reply delay set to {state.delay_ms} ms")
            elif cmd == "clamp" and len(parts) == 3:
                addr = int(parts[1], 16)
                with state.lock:
                    state.clamp_max[addr] = int(parts[2])
                print(f"Clamping 0x{addr:04x} max raw = {parts[2]}")
            else:
                print("Unknown command")
    except KeyboardInterrupt:
        pass
    finally:
        sock.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
