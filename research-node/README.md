# PNS Sentinel Debian Research Node

Python 3.10+ standard-library companion for APK inventory, offline packet-capture analysis and event correlation.

## Commands

```bash
python3 research-node/sentinel_research.py apk /path/to/base.apk --out apk-inventory.json
python3 research-node/sentinel_research.py apk /path/to/base.apk --deep --out-dir /data/pns-analysis/game-7.0.301 --out deep-inventory.json
python3 research-node/sentinel_research.py pcap /path/to/capture.pcapng --out pcap-analysis.json
python3 research-node/sentinel_research.py correlate events.jsonl --out correlations.json
```

APK inventory records SHA-256, ZIP/split/DEX/native/Unity asset inventory and availability of apkanalyzer, aapt, jadx, apktool and strings. Tool availability is not a claim that decompilation succeeded; each analyzer reports its own execution status.

The offline capture parser auto-detects classic PCAP and PCAPNG. Supported link types are Ethernet (including VLAN tags), Linux cooked v1/v2 and raw IP. It extracts IPv4/IPv6 TCP/UDP metadata, walks common IPv6 extension headers, redacts payload secrets and reconstructs best-effort per-direction TCP streams with explicit gap markers. It does not reassemble fragmented IP datagrams, decrypt TLS, decode unknown application framing, or capture live traffic. Length-prefix frame candidates remain heuristics, not protocol proof. Capture must be performed separately through an authorized, connectivity-preserving capture path.

The Android Worker now publishes APK inventory metadata, visual observation metadata and per-UID aggregate NetworkStats counters to a bounded process-local event timeline. The timeline is attached to authenticated task evidence without raw OCR screen text. NetworkStats counters are historical per-UID totals/deltas, not packet capture or payload visibility. Temporal correlations are candidate links only, not causal proof.

Run tests:
```bash
cd research-node && python3 -m unittest discover -s tests -v
```
