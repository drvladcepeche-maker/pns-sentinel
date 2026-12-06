import socket
import struct
import tempfile
import unittest
from pathlib import Path

from pns_capture_formats import parse_capture
from sentinel_research import pcap_report


def ethernet_ipv6_udp():
    src = socket.inet_pton(socket.AF_INET6, "2001:db8::1")
    dst = socket.inet_pton(socket.AF_INET6, "2001:db8::2")
    payload = b"safe-test-payload"
    udp = struct.pack("!HHHH", 12345, 443, 8 + len(payload), 0) + payload
    ipv6 = struct.pack("!IHBB", 6 << 28, len(udp), 17, 64) + src + dst + udp
    eth = b"\x00" * 12 + struct.pack("!H", 0x86DD)
    return eth + ipv6


def pcapng_section_and_packet(frame):
    endian = "<"
    def block(kind, body):
        total = 12 + len(body)
        total += (-total) % 4
        body = body + b"\x00" * (total - 12 - len(body))
        return struct.pack(endian + "II", kind, total) + body + struct.pack(endian + "I", total)
    shb_body = b"\x4d\x3c\x2b\x1a" + struct.pack(endian + "HHq", 1, 0, -1)
    idb_body = struct.pack(endian + "HHI", 1, 0, 65535)
    epb_body = struct.pack(endian + "IIIII", 0, 0, 1_000_000, len(frame), len(frame)) + frame
    return block(0x0A0D0D0A, shb_body) + block(1, idb_body) + block(6, epb_body)


class CaptureFormatTests(unittest.TestCase):
    def write_temp(self, content):
        handle = tempfile.NamedTemporaryFile(delete=False)
        handle.write(content)
        handle.close()
        self.addCleanup(Path(handle.name).unlink, missing_ok=True)
        return Path(handle.name)

    def test_classic_pcap_ipv6_udp(self):
        frame = ethernet_ipv6_udp()
        header = b"\xd4\xc3\xb2\xa1" + struct.pack("<HHiIII", 2, 4, 0, 0, 65535, 1)
        record = struct.pack("<IIII", 10, 500000, len(frame), len(frame)) + frame
        packets = list(parse_capture(self.write_temp(header + record)))
        self.assertEqual(len(packets), 1)
        self.assertEqual(packets[0]["ip_version"], 6)
        self.assertEqual(packets[0]["transport"], "udp")
        self.assertEqual(packets[0]["src_ip"], "2001:db8::1")
        self.assertEqual(packets[0]["src_port"], 12345)
        self.assertEqual(packets[0]["timestamp"], 10.5)

    def test_pcapng_ipv6_udp(self):
        frame = ethernet_ipv6_udp()
        packets = list(parse_capture(self.write_temp(pcapng_section_and_packet(frame))))
        self.assertEqual(len(packets), 1)
        self.assertEqual(packets[0]["ip_version"], 6)
        self.assertEqual(packets[0]["dst_ip"], "2001:db8::2")
        self.assertEqual(packets[0]["transport"], "udp")

    def test_pcap_report_uses_new_capture_decoder(self):
        frame = ethernet_ipv6_udp()
        path = self.write_temp(pcapng_section_and_packet(frame))
        report = pcap_report(path)
        self.assertEqual(report["packet_count"], 1)
        self.assertEqual(report["packets"][0]["ip_version"], 6)
        self.assertEqual(report["flows"][0]["key"][0], "udp")

    def test_truncated_classic_capture_rejected(self):
        header = b"\xd4\xc3\xb2\xa1" + struct.pack("<HHiIII", 2, 4, 0, 0, 65535, 1)
        with self.assertRaises(ValueError):
            list(parse_capture(self.write_temp(header + b"\x00\x01")))


if __name__ == "__main__":
    unittest.main()
