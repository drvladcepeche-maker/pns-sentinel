"""Capture container and IP decoder for PNS Sentinel research node.

Supports classic PCAP and PCAPNG, Ethernet/VLAN, Linux cooked capture,
raw IP, IPv4 and IPv6 TCP/UDP. Payloads are redacted before export.
This is passive evidence parsing; it does not decrypt TLS or alter traffic.
"""
from __future__ import annotations

import hashlib
import socket
import struct
from pathlib import Path
from typing import BinaryIO, Iterator



def _network_packet(frame: bytes, linktype: int, timestamp: float, original_length: int) -> dict | None:
    from sentinel_research import redact
    offset = 0
    ethertype = None
    if linktype == 1:  # Ethernet, including VLAN tags
        if len(frame) < 14:
            return None
        ethertype = struct.unpack("!H", frame[12:14])[0]
        offset = 14
        while ethertype in (0x8100, 0x88A8, 0x9100):
            if len(frame) < offset + 4:
                return None
            ethertype = struct.unpack("!H", frame[offset + 2:offset + 4])[0]
            offset += 4
    elif linktype == 101:  # DLT_RAW
        if not frame:
            return None
        version = frame[0] >> 4
        ethertype = 0x0800 if version == 4 else 0x86DD if version == 6 else None
    elif linktype == 113:  # Linux cooked v1
        if len(frame) < 16:
            return None
        ethertype = struct.unpack("!H", frame[14:16])[0]
        offset = 16
    elif linktype == 276:  # Linux cooked v2
        if len(frame) < 20:
            return None
        ethertype = struct.unpack("!H", frame[0:2])[0]
        offset = 20
    else:
        return None

    if ethertype == 0x0800:
        if len(frame) < offset + 20 or frame[offset] >> 4 != 4:
            return None
        ihl = (frame[offset] & 15) * 4
        if ihl < 20 or len(frame) < offset + ihl:
            return None
        total = struct.unpack("!H", frame[offset + 2:offset + 4])[0]
        if total < ihl:
            return None
        proto = frame[offset + 9]
        src = socket.inet_ntop(socket.AF_INET, frame[offset + 12:offset + 16])
        dst = socket.inet_ntop(socket.AF_INET, frame[offset + 16:offset + 20])
        frag = struct.unpack("!H", frame[offset + 6:offset + 8])[0]
        if frag & 0x1FFF:  # non-initial fragment has no transport header
            return None
        pos, end = offset + ihl, min(len(frame), offset + total)
        ip_version = 4
    elif ethertype == 0x86DD:
        if len(frame) < offset + 40 or frame[offset] >> 4 != 6:
            return None
        payload_len = struct.unpack("!H", frame[offset + 4:offset + 6])[0]
        next_header = frame[offset + 6]
        src = socket.inet_ntop(socket.AF_INET6, frame[offset + 8:offset + 24])
        dst = socket.inet_ntop(socket.AF_INET6, frame[offset + 24:offset + 40])
        pos, end = offset + 40, min(len(frame), offset + 40 + payload_len)
        # Walk bounded IPv6 extension headers. Skip non-initial fragments.
        for _ in range(8):
            if next_header in (0, 43, 60):  # Hop-by-Hop, Routing, Destination
                if pos + 2 > end:
                    return None
                length = (frame[pos + 1] + 1) * 8
                next_header, pos = frame[pos], pos + length
            elif next_header == 44:  # Fragment
                if pos + 8 > end:
                    return None
                fragment = struct.unpack("!H", frame[pos + 2:pos + 4])[0]
                if fragment & 0xFFF8:
                    return None
                next_header, pos = frame[pos], pos + 8
            elif next_header == 51:  # Authentication Header
                if pos + 2 > end:
                    return None
                length = (frame[pos + 1] + 2) * 4
                next_header, pos = frame[pos], pos + length
            else:
                break
        proto = next_header
        ip_version = 6
        if pos > end:
            return None
    else:
        return None

    if proto == 6:
        if pos + 20 > end:
            return None
        sp, dp, seq, ack = struct.unpack("!HHII", frame[pos:pos + 12])
        header_len = (frame[pos + 12] >> 4) * 4
        if header_len < 20 or pos + header_len > end:
            return None
        flags = frame[pos + 13]
        payload = frame[pos + header_len:end]
        transport = "tcp"
    elif proto == 17:
        if pos + 8 > end:
            return None
        sp, dp, udp_len = struct.unpack("!HHH", frame[pos:pos + 6])
        if udp_len < 8:
            return None
        payload = frame[pos + 8:min(end, pos + udp_len)]
        seq = ack = flags = 0
        transport = "udp"
    else:
        return None

    clean = redact(payload)
    return {
        "timestamp": timestamp, "ip_version": ip_version, "transport": transport,
        "src_ip": src, "src_port": sp, "dst_ip": dst, "dst_port": dp,
        "seq": seq, "ack": ack, "tcp_flags": flags,
        "captured_payload_bytes": len(payload),
        "payload_redacted_hex": clean.hex() if transport == "udp" else "",
        "payload_redacted_text": clean.decode("utf-8", "replace")[:4096] if clean and transport == "udp" else "",
        "_payload_hex": payload.hex(), "payload_sha256": hashlib.sha256(payload).hexdigest(),
        "redaction_applied": clean != payload, "original_length": original_length,
    }


def _classic_pcap(stream: BinaryIO) -> Iterator[dict]:
    header = stream.read(24)
    formats = {
        b"\xd4\xc3\xb2\xa1": ("<", 1e-6), b"\xa1\xb2\xc3\xd4": (">", 1e-6),
        b"\x4d\x3c\xb2\xa1": ("<", 1e-9), b"\xa1\xb2\x3c\x4d": (">", 1e-9),
    }
    if len(header) != 24 or header[:4] not in formats:
        raise ValueError("invalid or unsupported classic PCAP header")
    endian, scale = formats[header[:4]]
    _, major, minor, _, _, snaplen, linktype = struct.unpack(endian + "IHHIIII", header)
    if major != 2 or minor not in (2, 3, 4):
        raise ValueError(f"unsupported PCAP version {major}.{minor}")
    while True:
        ph = stream.read(16)
        if not ph:
            break
        if len(ph) != 16:
            raise ValueError("truncated PCAP packet header")
        sec, frac, caplen, origlen = struct.unpack(endian + "IIII", ph)
        if caplen > max(snaplen, 64 * 1024 * 1024):
            raise ValueError("PCAP captured length exceeds safety limit")
        frame = stream.read(caplen)
        if len(frame) != caplen:
            raise ValueError("truncated PCAP packet body")
        packet = _network_packet(frame, linktype, sec + frac * scale, origlen)
        if packet is not None:
            yield packet


def _pcapng(stream: BinaryIO) -> Iterator[dict]:
    interfaces: list[tuple[int, float]] = []
    endian = None
    while True:
        first = stream.read(8)
        if not first:
            break
        if len(first) != 8:
            raise ValueError("truncated PCAPNG block header")
        block_type_raw, length_raw = first[:4], first[4:]
        if block_type_raw == b"\x0a\x0d\x0d\x0a":
            bom = stream.read(4)
            if bom == b"\x4d\x3c\x2b\x1a":
                endian = "<"
            elif bom == b"\x1a\x2b\x3c\x4d":
                endian = ">"
            else:
                raise ValueError("invalid PCAPNG byte-order magic")
            total_len = struct.unpack(endian + "I", length_raw)[0]
            if total_len < 28 or total_len > 64 * 1024 * 1024:
                raise ValueError("invalid PCAPNG section length")
            rest = stream.read(total_len - 12)
            if len(rest) != total_len - 12:
                raise ValueError("truncated PCAPNG section header")
            if struct.unpack(endian + "I", rest[-4:])[0] != total_len:
                raise ValueError("PCAPNG section length trailer mismatch")
            interfaces = []
            continue
        if endian is None:
            raise ValueError("PCAPNG section header must be first")
        block_type = struct.unpack(endian + "I", block_type_raw)[0]
        total_len = struct.unpack(endian + "I", length_raw)[0]
        if total_len < 12 or total_len > 64 * 1024 * 1024:
            raise ValueError("invalid PCAPNG block length")
        body_and_trailer = stream.read(total_len - 8)
        if len(body_and_trailer) != total_len - 8:
            raise ValueError("truncated PCAPNG block")
        body, trailer = body_and_trailer[:-4], body_and_trailer[-4:]
        if struct.unpack(endian + "I", trailer)[0] != total_len:
            raise ValueError("PCAPNG block length trailer mismatch")
        if block_type == 1:  # Interface Description Block
            if len(body) < 8:
                raise ValueError("truncated PCAPNG interface block")
            linktype = struct.unpack(endian + "H", body[:2])[0]
            resolution = 1e-6
            pos = 8
            while pos + 4 <= len(body):
                code, size = struct.unpack(endian + "HH", body[pos:pos + 4])
                pos += 4
                if code == 0:
                    break
                value = body[pos:pos + size]
                if code == 9 and value:
                    raw = value[0]
                    resolution = (2.0 ** -(raw & 0x7F)) if raw & 0x80 else (10.0 ** -raw)
                pos += (size + 3) & ~3
            interfaces.append((linktype, resolution))
        elif block_type == 6:  # Enhanced Packet Block
            if len(body) < 20:
                raise ValueError("truncated PCAPNG enhanced packet block")
            interface_id, high, low, caplen, origlen = struct.unpack(endian + "IIIII", body[:20])
            if interface_id >= len(interfaces):
                raise ValueError("PCAPNG packet references unknown interface")
            if caplen > 64 * 1024 * 1024 or 20 + ((caplen + 3) & ~3) > len(body):
                raise ValueError("invalid PCAPNG captured packet length")
            linktype, resolution = interfaces[interface_id]
            timestamp = ((high << 32) | low) * resolution
            packet = _network_packet(body[20:20 + caplen], linktype, timestamp, origlen)
            if packet is not None:
                yield packet
        elif block_type == 2:  # Obsolete Packet Block
            if len(body) < 20:
                continue
            interface_id, drops, high, low, caplen, origlen = struct.unpack(endian + "HHIIII", body[:20])
            if interface_id >= len(interfaces) or caplen > 64 * 1024 * 1024 or 20 + ((caplen + 3) & ~3) > len(body):
                continue
            linktype, resolution = interfaces[interface_id]
            packet = _network_packet(body[20:20 + caplen], linktype, ((high << 32) | low) * resolution, origlen)
            if packet is not None:
                yield packet


def parse_capture(path: Path) -> Iterator[dict]:
    """Auto-detect and parse classic PCAP or PCAPNG into sanitized packet records."""
    with path.open("rb") as stream:
        magic = stream.read(4)
        stream.seek(0)
        if magic == b"\x0a\x0d\x0d\x0a":
            yield from _pcapng(stream)
        else:
            yield from _classic_pcap(stream)
