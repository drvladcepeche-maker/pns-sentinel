# Pinned Android network forwarding components

The opt-in Android per-app forwarding path uses two upstream MIT-licensed native components:

- HevSocks5Tunnel 2.20.0 — https://github.com/heiher/hev-socks5-tunnel
  - Commit: `75dbc1e9ace6c70d3d1b94df7c283efe1de7effc`
  - Provides the TUN-to-SOCKS5 forwarding engine, TCP and UDP support, IPv4/IPv6 and tunnel counters.
- HevSocks5Server 2.14.0 — https://github.com/heiher/hev-socks5-server
  - Commit: `c99cc444098608f2b903cb5c450f9d86c5635220`
  - Provides a loopback-only SOCKS5 server with CONNECT and UDP ASSOCIATE.

`scripts/build-network-tunnel-android.sh` checks out those exact commits, including their pinned submodules, and builds arm64-v8a shared libraries with the Android NDK. The generated binaries are not committed.

## Routing and safety design

- Android's VPN consent screen is mandatory.
- The VPN allowlist contains only the selected Puzzles & Survival package.
- The Worker app and local SOCKS5 server remain outside the VPN, preventing a self-routing loop.
- The SOCKS5 server binds only to 127.0.0.1.
- The VPN service is opt-in and has a persistent Android notification and explicit stop control.
- If the proxy listener or native TUN worker fails to start, the service tears down the TUN and local proxy.
- This stage reports tunnel packet/byte counters only. It does not persist packet payloads, decrypt TLS, or modify game traffic.
- Full packet metadata/payload analysis and redaction remain a separate release gate; do not describe this forwarding layer alone as complete Network Intelligence.

The application includes the upstream license texts alongside this notice.

## PNS in-memory packet tap patch

The build script applies scripts/patch-hev-packet-tap.py to the pinned HevSocks5Tunnel checkout and copies pns-packet-tap.c/.h into its source tree before NDK compilation. The tap is a bounded 512-slot, 2,048-byte-per-packet memory ring. It records both TUN directions, wipes slots after draining, wipes the ring on stop/start, and exposes a drop counter. The Android process drains it once per second.

NetworkPacketAnalyzer emits only safe flow metadata: endpoints, counters, DNS query name, HTTP method/host/path without query, TLS ClientHello SNI when present in one packet, TLS/QUIC encrypted classification and heuristic length-prefix candidates. It does not persist raw packet bytes, HTTP headers/bodies, authorization, cookies or credentials. TCP stream reassembly remains an open implementation item; segmented TLS/HTTP handshakes may be classified as incomplete/opaque.
