#!/usr/bin/env python3
"""Read-only sampler of Android TCP socket metadata for Worker/action correlation.

This records connection state and peer addresses only. It does not capture packets,
payloads, credentials, TLS contents, or modify the device/network.
"""
import argparse
import datetime as dt
import json
import re
import subprocess
import sys
import time
from pathlib import Path


def adb(args, port, serial, timeout=8):
    command = ["adb", "-P", str(port), "-s", serial, *args]
    result = subprocess.run(command, capture_output=True, text=True, timeout=timeout)
    if result.returncode != 0:
        detail = (result.stderr or result.stdout).strip()
        raise RuntimeError(f"ADB command failed ({result.returncode}): {detail[:300]}")
    return result.stdout.replace("\r", "")


def package_metadata(package, port, serial):
    text = adb(["shell", "dumpsys", "package", package], port, serial)
    uid_match = re.search(r"\buserId=(\d+)", text)
    version_match = re.search(r"\bversionName=([^\s]+)", text)
    if not uid_match:
        raise RuntimeError(f"Could not resolve Android UID for {package}")
    return {"uid": int(uid_match.group(1)), "version": version_match.group(1) if version_match else "unknown"}


def foreground_activity(port, serial):
    text = adb(["shell", "dumpsys", "activity", "activities"], port, serial)
    for line in text.splitlines():
        if "topResumedActivity=" in line or "mResumedActivity:" in line:
            return line.strip()[:500]
    return "unknown"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="b1c59069")
    parser.add_argument("--adb-port", type=int, default=5038)
    parser.add_argument("--game-package", default="com.global.ztmslg")
    parser.add_argument("--worker-package", default="com.psurvival.worker.migrated")
    parser.add_argument("--duration", type=float, default=60.0)
    parser.add_argument("--interval", type=float, default=1.0)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.duration <= 0 or not 0.25 <= args.interval <= 10:
        parser.error("duration must be positive and interval must be between 0.25 and 10 seconds")

    game = package_metadata(args.game_package, args.adb_port, args.serial)
    worker = package_metadata(args.worker_package, args.adb_port, args.serial)
    tracked_uids = {game["uid"], worker["uid"]}

    args.output.parent.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    next_sample = started
    sample_index = 0
    with args.output.open("w", encoding="utf-8") as output:
        while time.monotonic() - started < args.duration:
            wall = dt.datetime.now(dt.timezone.utc)
            mono_ns = time.monotonic_ns()
            socket_text = adb(["shell", "ss", "-tnpe"], args.adb_port, args.serial)
            device_clock_text = adb(
                ["shell", "sh", "-c", "date -u +%s.%N; cat /proc/uptime"],
                args.adb_port,
                args.serial,
            ).splitlines()
            device_wall_clock_ms = int(float(device_clock_text[0].strip()) * 1000) if device_clock_text else None
            device_uptime_seconds = (
                float(device_clock_text[1].split()[0])
                if len(device_clock_text) > 1 and device_clock_text[1].split()
                else None
            )
            socket_lines = []
            for line in socket_text.splitlines():
                match = re.search(r"\buid[:=](\d+)", line)
                if match and int(match.group(1)) in tracked_uids:
                    socket_lines.append(line.strip()[:500])
            row = {
                "schema_version": 1,
                "sample_index": sample_index,
                "timestamp_utc": wall.isoformat(timespec="milliseconds"),
                "monotonic_ns": mono_ns,
                "device_wall_clock_ms": device_wall_clock_ms,
                "device_uptime_seconds": device_uptime_seconds,
                "device_serial": args.serial,
                "game": {
                    "package": args.game_package,
                    "uid": game["uid"],
                    "version": game["version"],
                },
                "worker": {
                    "package": args.worker_package,
                    "uid": worker["uid"],
                    "version": worker["version"],
                },
                "foreground_activity": foreground_activity(args.adb_port, args.serial),
                "socket_lines": socket_lines,
                "socket_count": len(socket_lines),
                "capture_scope": "tcp_socket_metadata_only",
                "payload_capture": False,
            }
            output.write(json.dumps(row, ensure_ascii=False) + "\n")
            output.flush()
            sample_index += 1
            next_sample += args.interval
            delay = next_sample - time.monotonic()
            if delay > 0:
                time.sleep(delay)

    print(json.dumps({
        "output": str(args.output),
        "samples": sample_index,
        "game_uid": game["uid"],
        "worker_uid": worker["uid"],
        "game_version": game["version"],
        "worker_version": worker["version"],
        "payload_capture": False,
    }, ensure_ascii=False))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"observer error: {error}", file=sys.stderr)
        raise SystemExit(2)
