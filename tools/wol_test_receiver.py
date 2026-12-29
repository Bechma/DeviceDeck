#!/usr/bin/env python3
"""Standalone Wake-on-LAN (WoL) UDP test receiver for DeviceDeck functional verification.

Listens on a UDP port (default 0.0.0.0:9999) and validates incoming 102-byte WoL magic packets
(6 bytes of 0xFF followed by 16 repetitions of the 6-byte target MAC address).

When testing against the Android Emulator, point DeviceDeck at host `10.0.2.2` and the chosen port
(the emulator maps 10.0.2.2 directly to the host machine's loopback interface).
"""

from __future__ import annotations

import argparse
import json
import signal
import socket
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

MAGIC_PACKET_SIZE = 102
SYNC_STREAM = b"\xff" * 6


def normalize_mac(mac: str) -> str:
    compact = mac.strip().replace(":", "").replace("-", "").replace(".", "").replace(" ", "").upper()
    if len(compact) != 12 or any(ch not in "0123456789ABCDEF" for ch in compact):
        raise ValueError(f"Invalid MAC address: {mac!r}")
    return ":".join(compact[i : i + 2] for i in range(0, 12, 2))


def parse_magic_packet(payload: bytes) -> str | None:
    if len(payload) != MAGIC_PACKET_SIZE:
        return None
    if not payload.startswith(SYNC_STREAM):
        return None
    mac_bytes = payload[6:12]
    if payload[6:] != mac_bytes * 16:
        return None
    return ":".join(f"{b:02X}" for b in mac_bytes)


def main() -> int:
    parser = argparse.ArgumentParser(description="Wake-on-LAN UDP test receiver for DeviceDeck")
    parser.add_argument("--host", default="0.0.0.0", help="Bind IP address (default: 0.0.0.0)")
    parser.add_argument("--port", type=int, default=9999, help="UDP port to listen on (0 = ephemeral, default: 9999)")
    parser.add_argument("--expect-mac", default=None, help="Exit 0 once this MAC receives --min-packets valid packets")
    parser.add_argument("--min-packets", type=int, default=1, help="Minimum valid packets required when --expect-mac is set")
    parser.add_argument("--timeout", type=float, default=0.0, help="Optional timeout in seconds (0 = run until Ctrl+C)")
    parser.add_argument("--json-output", type=Path, default=None, help="Write received packet summary as JSON on exit")
    args = parser.parse_args()

    expected_mac = normalize_mac(args.expect_mac) if args.expect_mac else None
    running = True

    def handle_signal(_signum, _frame):
        nonlocal running
        running = False

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.bind((args.host, args.port))
    bound_host, bound_port = sock.getsockname()
    sock.settimeout(0.5)

    print(
        f"[wol-receiver] Listening on udp://{bound_host}:{bound_port} "
        f"(from Android Emulator use 10.0.2.2:{bound_port})",
        flush=True,
    )

    records: list[dict] = []
    matched_count = 0
    deadline = (time.monotonic() + args.timeout) if args.timeout > 0 else None

    try:
        while running:
            if deadline is not None and time.monotonic() >= deadline:
                break
            try:
                data, addr = sock.recvfrom(2048)
            except socket.timeout:
                continue
            except OSError:
                break

            parsed_mac = parse_magic_packet(data)
            event = {
                "timestamp": datetime.now(timezone.utc).isoformat(),
                "source_ip": addr[0],
                "source_port": addr[1],
                "length": len(data),
                "valid_magic_packet": parsed_mac is not None,
                "mac_address": parsed_mac,
            }
            records.append(event)

            if parsed_mac:
                print(
                    f"[wol-receiver] VALID WoL magic packet ({len(data)}B) "
                    f"MAC={parsed_mac} from {addr[0]}:{addr[1]}",
                    flush=True,
                )
                if expected_mac is None or parsed_mac == expected_mac:
                    matched_count += 1
                    if expected_mac is not None and matched_count >= args.min_packets:
                        break
            else:
                print(
                    f"[wol-receiver] Non-WoL UDP datagram ({len(data)}B) from {addr[0]}:{addr[1]}",
                    flush=True,
                )
    finally:
        sock.close()
        if args.json_output is not None:
            args.json_output.parent.mkdir(parents=True, exist_ok=True)
            args.json_output.write_text(
                json.dumps(
                    {
                        "bound_host": bound_host,
                        "bound_port": bound_port,
                        "expected_mac": expected_mac,
                        "matched_count": matched_count,
                        "packets": records,
                    },
                    indent=2,
                ),
                encoding="utf-8",
            )

    if expected_mac is not None:
        if matched_count >= args.min_packets:
            print(
                f"[wol-receiver] PASS: received {matched_count} valid WoL packet(s) for {expected_mac}",
                flush=True,
            )
            return 0
        print(
            f"[wol-receiver] FAIL: expected >= {args.min_packets} packet(s) for {expected_mac}, got {matched_count}",
            file=sys.stderr,
            flush=True,
        )
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
