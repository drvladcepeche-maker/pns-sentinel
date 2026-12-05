# PNS Sentinel Debian Research Node

Python 3.10+ standard-library companion for APK inventory, offline PCAP analysis and event correlation.

## Commands

```bash
python3 research-node/sentinel_research.py apk /path/to/base.apk --out apk-inventory.json
python3 research-node/sentinel_research.py apk /path/to/base.apk --deep --out-dir /data/pns-analysis/game-7.0.301 --out deep-inventory.json
python3 research-node/sentinel_research.py pcap /path/to/capture.pcap --out pcap-analysis.json
python3 research-node/sentinel_research.py correlate events.jsonl --out correlations.json
```

APK inventory records SHA-256, ZIP/split/DEX/native/Unity asset inventory and availability of apkanalyzer, aapt, jadx, apktool and strings. Tool availability is not a claim that decompilation succeeded; dedicated adapters will invoke each analyzer and persist their outputs.

PCAP parser supports classic PCAP with Ethernet or raw IPv4 link types and TCP/UDP packets. It emits flow metadata and redacted payload previews/hashes. It does not decrypt TLS, decode unknown application framing, or capture live traffic. IPv6, PCAPNG, fragmented IP reassembly and TCP stream reassembly are explicitly not yet supported. Capture must be performed separately through an authorized, connectivity-preserving capture path.

Correlation produces temporal candidate links only; it is not causal proof. Every downstream report must preserve provenance and confidence.

Run tests:
```bash
cd research-node && python3 -m unittest discover -s tests -v
```
