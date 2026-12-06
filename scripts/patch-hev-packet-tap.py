#!/usr/bin/env python3
"""Apply the pinned PNS in-memory packet-tap patch to HevSocks5Tunnel 2.20.0."""
from pathlib import Path
import sys
import re

root = Path(sys.argv[1]).resolve()
tunnel_c = root / "src/hev-socks5-tunnel.c"
jni_c = root / "src/hev-jni.c"
if not tunnel_c.is_file() or not jni_c.is_file():
    raise SystemExit("Unexpected HevSocks5Tunnel source tree")

def replace_once(path: Path, old: str, new: str) -> None:
    content = path.read_text()
    if new in content:
        return
    if old not in content:
        raise SystemExit(f"Patch anchor missing in {path.name}: {old[:90]!r}")
    path.write_text(content.replace(old, new, 1))


def replace_regex_once(path: Path, pattern: str, replacement: str) -> None:
    content = path.read_text()
    if "TProxyDrainPackets" in content:
        return
    updated, count = re.subn(pattern, replacement, content, count=1)
    if count != 1:
        raise SystemExit(f"Regex patch anchor missing in {path.name}: {pattern!r}")
    path.write_text(updated)

replace_once(
    tunnel_c,
    '#include "hev-socks5-tunnel.h"\n',
    '#include "hev-socks5-tunnel.h"\n#include "pns-packet-tap.h"\n',
)
replace_once(
    tunnel_c,
    '    ssize_t s;\n\n    s = hev_tunnel_write (tun_fd, p);',
    '    ssize_t s;\n\n    s = hev_tunnel_write (tun_fd, p);',
)
replace_once(
    tunnel_c,
    '        LOG_W ("socks5 tunnel write");\n        return ERR_IF;\n    }\n\n    stat_rx_packets++;',
    '        LOG_W ("socks5 tunnel write");\n        return ERR_IF;\n    }\n\n'
    '    /* Direction 1: packets successfully delivered back to the game app. */\n'
    '    pns_packet_tap_record_pbuf (p, 1);\n'
    '    stat_rx_packets++;',
)
replace_once(
    tunnel_c,
    '        buf = tunnel_compact_pbuf (buf);\n\n        data = buf->payload;',
    '        buf = tunnel_compact_pbuf (buf);\n\n'
    '        /* Direction 0: packets emitted by the game app into the TUN. */\n'
    '        pns_packet_tap_record_pbuf (buf, 0);\n\n'
    '        data = buf->payload;',
)
replace_once(
    jni_c,
    '#include "hev-main.h"\n',
    '#include "hev-main.h"\n#include "pns-packet-tap.h"\n',
)
replace_once(
    jni_c,
    'static jlongArray native_get_stats (JNIEnv *env, jobject thiz);\n',
    'static jlongArray native_get_stats (JNIEnv *env, jobject thiz);\n'
    'static jbyteArray native_drain_packets (JNIEnv *env, jobject thiz);\n'
    'static jlong native_get_tap_dropped (JNIEnv *env, jobject thiz);\n',
)
replace_regex_once(
    jni_c,
    r'    \{ "TProxyGetStats", "\(\)\[J",\s+\(void \*\)native_get_stats \},',
    '    { "TProxyGetStats", "()[J",\n'
    '      (void *)native_get_stats },\n'
    '    { "TProxyDrainPackets", "()[B",\n'
    '      (void *)native_drain_packets },\n'
    '    { "TProxyGetTapDroppedPackets", "()J",\n'
    '      (void *)native_get_tap_dropped },',
)

replace_once(
    jni_c,
    '    atomic_store_explicit (&is_running, 1, memory_order_release);\n'
    '    res = pthread_create (&work_thread, NULL, thread_handler, tdata);',
    '    pns_packet_tap_reset ();\n'
    '    atomic_store_explicit (&is_running, 1, memory_order_release);\n'
    '    res = pthread_create (&work_thread, NULL, thread_handler, tdata);',
)
replace_once(
    jni_c,
    '\n#endif /* ANDROID */',
    '''
static jbyteArray
native_drain_packets (JNIEnv *env, jobject thiz)
{
    const size_t capacity = 1100000;
    uint8_t *buffer = malloc (capacity);
    size_t length;
    jbyteArray result;

    if (!buffer)
        return NULL;

    length = pns_packet_tap_drain (buffer, capacity);
    result = (*env)->NewByteArray (env, (jsize)length);
    if (result && length)
        (*env)->SetByteArrayRegion (env, result, 0, (jsize)length,
                                    (const jbyte *)buffer);
    memset (buffer, 0, capacity);
    free (buffer);
    return result;
}

static jlong
native_get_tap_dropped (JNIEnv *env, jobject thiz)
{
    return (jlong)pns_packet_tap_dropped ();
}

#endif /* ANDROID */''',
)

replace_once(
    jni_c,
    '    thread_joinable = 0;\\n    atomic_store_explicit (&is_running, 0, memory_order_release);\\nexit:',
    '    thread_joinable = 0;\\n    atomic_store_explicit (&is_running, 0, memory_order_release);\\n'
    '    pns_packet_tap_reset ();\\nexit:',
)
