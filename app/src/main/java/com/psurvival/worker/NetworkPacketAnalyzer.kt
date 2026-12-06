package com.psurvival.worker

import org.json.JSONObject
import java.net.InetAddress
import java.util.LinkedHashMap
import java.util.Locale

/**
 * Parses bounded in-memory TUN packets into safe flow/protocol metadata.
 * Raw packet bytes are never returned, logged, or persisted.
 */
internal class NetworkPacketAnalyzer {
    private data class FlowKey(
        val protocol: String,
        val remoteIp: String,
        val remotePort: Int,
        val localPort: Int
    )

    private data class PacketInfo(
        val key: FlowKey,
        val direction: Int,
        val packetBytes: Int,
        val payloadBytes: Int,
        val classification: String,
        val sni: String? = null,
        val dnsName: String? = null,
        val httpMethod: String? = null,
        val httpPath: String? = null,
        val httpHost: String? = null,
        val httpStatus: Int? = null,
        val quicVersion: String? = null,
        val lengthPrefixBytes: Int? = null,
        val tcpSequence: Long? = null,
        val tcpSyn: Boolean = false,
        val tcpClose: Boolean = false,
        val tcpPayload: ByteArray? = null
    )

    private data class FlowState(
        val key: FlowKey,
        val firstSeenMs: Long,
        var lastSeenMs: Long,
        var samplePackets: Long = 0,
        var sampleBytes: Long = 0,
        var txPackets: Long = 0,
        var rxPackets: Long = 0,
        var txBytes: Long = 0,
        var rxBytes: Long = 0,
        var classification: String = "no_payload",
        var sni: String? = null,
        var dnsName: String? = null,
        var httpMethod: String? = null,
        var httpPath: String? = null,
        var httpHost: String? = null,
        var httpStatus: Int? = null,
        var quicVersion: String? = null,
        var lengthPrefixBytes: Int? = null,
        val txStream: TcpStreamReassembler = TcpStreamReassembler(),
        val rxStream: TcpStreamReassembler = TcpStreamReassembler()
    )

    private val flows = LinkedHashMap<FlowKey, FlowState>()

    @Synchronized
    fun consumePackedBatch(batch: ByteArray, nowMs: Long = System.currentTimeMillis()): Int {
        var offset = 0
        var parsed = 0
        try {
            while (offset + PACKET_RECORD_HEADER <= batch.size) {
                val direction = batch[offset].toInt() and 0xff
                val flags = batch[offset + 1].toInt() and 0xff
                val packetLength = ((batch[offset + 2].toInt() and 0xff) shl 8) or
                    (batch[offset + 3].toInt() and 0xff)
                offset += PACKET_RECORD_HEADER
                if (packetLength <= 0 || offset + packetLength > batch.size) break
                if (flags and FLAG_TRUNCATED == 0) {
                    parsePacket(batch, offset, packetLength, direction, nowMs)?.let {
                        updateFlow(it, nowMs)
                        parsed++
                    }
                }
                offset += packetLength
            }
        } finally {
            // Wipe the Java copy of raw packet bytes immediately after parsing.
            batch.fill(0)
        }
        return parsed
    }

    @Synchronized
    fun drainObservations(nowMs: Long = System.currentTimeMillis()): List<JSONObject> {
        val result = ArrayList<JSONObject>()
        val iterator = flows.values.iterator()
        while (iterator.hasNext()) {
            val flow = iterator.next()
            val idleFor = nowMs - flow.lastSeenMs
            if (idleFor > STREAM_IDLE_WIPE_MS) {
                flow.txStream.reset()
                flow.rxStream.reset()
                if (flow.classification == "tcp_stream_pending") {
                    flow.classification = "tcp_stream_incomplete_idle"
                }
            }
            if (idleFor > FLOW_IDLE_TTL_MS) {
                flow.txStream.clear()
                flow.rxStream.clear()
                iterator.remove()
                continue
            }
            if (flow.samplePackets == 0L) continue
            val event = JSONObject()
                .put("source", "vpn_tun_packet_tap")
                .put("protocol", flow.key.protocol)
                .put("remote_ip", flow.key.remoteIp)
                .put("remote_port", flow.key.remotePort)
                .put("local_port", flow.key.localPort)
                .put("sample_packets", flow.samplePackets)
                .put("sample_bytes", flow.sampleBytes)
                .put("tx_packets", flow.txPackets)
                .put("rx_packets", flow.rxPackets)
                .put("tx_bytes", flow.txBytes)
                .put("rx_bytes", flow.rxBytes)
                .put("first_seen_ms", flow.firstSeenMs)
                .put("last_seen_ms", flow.lastSeenMs)
                .put("payload_classification", flow.classification)
                .put("raw_payload_persisted", false)
            flow.sni?.let { event.put("tls_sni", it) }
            flow.dnsName?.let { event.put("dns_query", it) }
            flow.httpMethod?.let { event.put("http_method", it) }
            flow.httpPath?.let { event.put("http_path_without_query", it) }
            flow.httpHost?.let { event.put("http_host", it) }
            flow.httpStatus?.let { event.put("http_status", it) }
            flow.quicVersion?.let { event.put("quic_version", it) }
            flow.lengthPrefixBytes?.let {
                event.put("length_prefix_candidate_bytes", it)
                    .put("framing_confidence", "heuristic_only")
            }
            result.add(event)
            flow.samplePackets = 0
            flow.sampleBytes = 0
            flow.txPackets = 0
            flow.rxPackets = 0
            flow.txBytes = 0
            flow.rxBytes = 0
        }
        return result
    }

    @Synchronized
    fun clear() {
        flows.values.forEach { it.txStream.clear(); it.rxStream.clear() }
        flows.clear()
    }

    private fun updateFlow(packet: PacketInfo, nowMs: Long) {
        if (!flows.containsKey(packet.key) && flows.size >= MAX_FLOWS) {
            val oldest = flows.values.minByOrNull { it.lastSeenMs }
            if (oldest != null) {
                oldest.txStream.clear()
                oldest.rxStream.clear()
                flows.remove(oldest.key)
            }
        }
        val flow = flows.getOrPut(packet.key) {
            FlowState(packet.key, nowMs, nowMs)
        }
        flow.lastSeenMs = nowMs
        flow.samplePackets++
        flow.sampleBytes += packet.packetBytes
        if (packet.direction == DIRECTION_GAME_TO_NETWORK) {
            flow.txPackets++
            flow.txBytes += packet.packetBytes
        } else {
            flow.rxPackets++
            flow.rxBytes += packet.packetBytes
        }

        if (packet.key.protocol == "tcp") {
            val stream = if (packet.direction == DIRECTION_GAME_TO_NETWORK) flow.txStream else flow.rxStream
            val segment = packet.tcpPayload ?: ByteArray(0)
            val hasSegmentPayload = segment.isNotEmpty()
            val assembled = try {
                stream.append(packet.tcpSequence ?: 0L, packet.tcpSyn, segment)
            } finally {
                segment.fill(0)
            }
            if (assembled != null) {
                val details = try {
                    classifyTcp(assembled, packet.key.remotePort)
                } finally {
                    assembled.fill(0)
                }
                if (details != null) {
                    applyPayloadDetails(flow, details)
                    stream.clear()
                } else if (flow.classification == "no_payload") {
                    flow.classification = "tcp_stream_pending"
                }
            } else if (hasSegmentPayload && flow.classification == "no_payload") {
                flow.classification = "tcp_stream_pending"
            }
            if (packet.tcpClose) {
                flow.txStream.reset()
                flow.rxStream.reset()
                if (flow.classification == "tcp_stream_pending") {
                    flow.classification = "tcp_stream_incomplete_on_close"
                }
            }
        } else {
            applyPayloadDetails(flow, PayloadDetails(
                packet.classification,
                packet.sni,
                packet.dnsName,
                packet.httpMethod,
                packet.httpPath,
                packet.httpHost,
                packet.httpStatus,
                packet.quicVersion,
                packet.lengthPrefixBytes
            ))
        }
    }

    private fun applyPayloadDetails(flow: FlowState, details: PayloadDetails) {
        if (details.classification != "no_payload") flow.classification = details.classification
        details.sni?.let { flow.sni = it }
        details.dnsName?.let { flow.dnsName = it }
        details.httpMethod?.let { flow.httpMethod = it }
        details.httpPath?.let { flow.httpPath = it }
        details.httpHost?.let { flow.httpHost = it }
        details.httpStatus?.let { flow.httpStatus = it }
        details.quicVersion?.let { flow.quicVersion = it }
        details.lengthPrefixBytes?.let { flow.lengthPrefixBytes = it }
    }

    private fun parsePacket(
        bytes: ByteArray,
        start: Int,
        length: Int,
        direction: Int,
        nowMs: Long
    ): PacketInfo? {
        if (direction !in DIRECTION_GAME_TO_NETWORK..DIRECTION_NETWORK_TO_GAME || length < 20) return null
        val version = (u8(bytes, start) ushr 4)
        var offset: Int
        var protocol: Int
        var source: String
        var destination: String
        var packetEnd: Int

        if (version == 4) {
            val headerLength = (u8(bytes, start) and 0x0f) * 4
            val totalLength = u16(bytes, start + 2)
            if (headerLength < 20 || totalLength < headerLength || totalLength > length) return null
            packetEnd = start + totalLength
            protocol = u8(bytes, start + 9)
            source = ipAddress(bytes, start + 12, 4) ?: return null
            destination = ipAddress(bytes, start + 16, 4) ?: return null
            val fragment = u16(bytes, start + 6) and 0x3fff
            if (fragment != 0) return null
            offset = start + headerLength
        } else if (version == 6) {
            if (length < 40) return null
            val payloadLength = u16(bytes, start + 4)
            if (payloadLength + 40 > length) return null
            packetEnd = start + 40 + payloadLength
            source = ipAddress(bytes, start + 8, 16) ?: return null
            destination = ipAddress(bytes, start + 24, 16) ?: return null
            protocol = u8(bytes, start + 6)
            offset = start + 40
            var extensions = 0
            while (protocol in IPV6_EXTENSION_HEADERS && extensions++ < 8) {
                if (offset + 2 > packetEnd) return null
                val next = u8(bytes, offset)
                val extensionLength = when (protocol) {
                    IPV6_FRAGMENT -> 8
                    IPV6_AH -> (u8(bytes, offset + 1) + 2) * 4
                    else -> (u8(bytes, offset + 1) + 1) * 8
                }
                if (extensionLength <= 0 || offset + extensionLength > packetEnd) return null
                if (protocol == IPV6_FRAGMENT && (u16(bytes, offset + 2) and 0xfff9) != 0) return null
                protocol = next
                offset += extensionLength
            }
        } else {
            return null
        }

        val sourcePort: Int
        val destinationPort: Int
        val payloadStart: Int
        val payloadLength: Int
        val protocolName: String
        var tcpSequence: Long? = null
        var tcpSyn = false
        var tcpClose = false

        when (protocol) {
            IP_TCP -> {
                if (offset + 20 > packetEnd) return null
                sourcePort = u16(bytes, offset)
                destinationPort = u16(bytes, offset + 2)
                tcpSequence = u32(bytes, offset + 4)
                val tcpFlags = u8(bytes, offset + 13)
                tcpSyn = (tcpFlags and 0x02) != 0
                tcpClose = (tcpFlags and 0x05) != 0
                val tcpHeaderLength = ((u8(bytes, offset + 12) ushr 4) * 4)
                if (tcpHeaderLength < 20 || offset + tcpHeaderLength > packetEnd) return null
                payloadStart = offset + tcpHeaderLength
                payloadLength = packetEnd - payloadStart
                protocolName = "tcp"
            }
            IP_UDP -> {
                if (offset + 8 > packetEnd) return null
                sourcePort = u16(bytes, offset)
                destinationPort = u16(bytes, offset + 2)
                val udpLength = u16(bytes, offset + 4)
                if (udpLength < 8) return null
                payloadStart = offset + 8
                payloadLength = (udpLength - 8).coerceAtMost(packetEnd - payloadStart)
                protocolName = "udp"
            }
            else -> return null
        }

        val outgoing = direction == DIRECTION_GAME_TO_NETWORK
        val remoteIp = if (outgoing) destination else source
        val remotePort = if (outgoing) destinationPort else sourcePort
        val localPort = if (outgoing) sourcePort else destinationPort
        val key = FlowKey(protocolName, remoteIp, remotePort, localPort)
        val payload = if (payloadLength > 0) bytes.copyOfRange(payloadStart, payloadStart + payloadLength) else ByteArray(0)
        if (protocolName == "tcp") {
            return PacketInfo(
                key = key,
                direction = direction,
                packetBytes = packetEnd - start,
                payloadBytes = payloadLength,
                classification = if (payloadLength > 0) "tcp_stream_pending" else "no_payload",
                tcpSequence = tcpSequence,
                tcpSyn = tcpSyn,
                tcpClose = tcpClose,
                tcpPayload = payload
            )
        }
        val details = try {
            classifyUdp(payload, remotePort, outgoing)
        } finally {
            payload.fill(0)
        }

        return PacketInfo(
            key = key,
            direction = direction,
            packetBytes = packetEnd - start,
            payloadBytes = payloadLength,
            classification = details.classification,
            sni = details.sni,
            dnsName = details.dnsName,
            httpMethod = details.httpMethod,
            httpPath = details.httpPath,
            httpHost = details.httpHost,
            httpStatus = details.httpStatus,
            quicVersion = details.quicVersion,
            lengthPrefixBytes = details.lengthPrefixBytes
        )
    }

    private data class PayloadDetails(
        val classification: String,
        val sni: String? = null,
        val dnsName: String? = null,
        val httpMethod: String? = null,
        val httpPath: String? = null,
        val httpHost: String? = null,
        val httpStatus: Int? = null,
        val quicVersion: String? = null,
        val lengthPrefixBytes: Int? = null
    )

    private fun classifyTcp(payload: ByteArray, remotePort: Int): PayloadDetails? {
        if (payload.isEmpty()) return null
        if (payload.size >= 5 && u8(payload, 0) == 0x16 && u8(payload, 1) == 0x03) {
            val recordLength = u16(payload, 3)
            if (payload.size < recordLength + 5) {
                return if (payload.size >= MAX_TCP_CLASSIFY_BYTES) {
                    PayloadDetails("tls_handshake_incomplete")
                } else null
            }
            val isClientHello = payload.size >= 6 && u8(payload, 5) == 1
            val sni = if (isClientHello) parseTlsClientHelloSni(payload) else null
            return PayloadDetails(
                if (isClientHello) "tls_client_hello" else "tls_handshake_metadata_only",
                sni = sni
            )
        }
        if (payload.size >= 5 && u8(payload, 0) == 0x17 && u8(payload, 1) == 0x03) {
            return PayloadDetails("encrypted_tls_application_data")
        }
        val http = parseHttpMetadata(payload)
        if (http != null) return http
        val prefix = candidateLengthPrefix(payload)
        if (prefix != null) return PayloadDetails("length_prefixed_binary_candidate", lengthPrefixBytes = prefix)
        if (payload.size >= MAX_TCP_CLASSIFY_BYTES) {
            return PayloadDetails(if (remotePort == 443) "encrypted_or_unknown_tcp" else "opaque_tcp_payload")
        }
        return null
    }

    private fun classifyUdp(payload: ByteArray, remotePort: Int, outgoing: Boolean): PayloadDetails {
        if (payload.isEmpty()) return PayloadDetails("no_payload")
        if (outgoing && remotePort == 53) {
            parseDnsQuestion(payload)?.let { return PayloadDetails("dns_query", dnsName = it) }
        }
        if (payload.size >= 6 && remotePort == 443 && (u8(payload, 0) and 0x80) != 0) {
            val version = ((u8(payload, 1).toLong() shl 24) or
                (u8(payload, 2).toLong() shl 16) or
                (u8(payload, 3).toLong() shl 8) or u8(payload, 4).toLong())
            return PayloadDetails("encrypted_quic", quicVersion = "0x%08x".format(Locale.ROOT, version))
        }
        return PayloadDetails("opaque_udp_payload")
    }

    private fun parseHttpMetadata(payload: ByteArray): PayloadDetails? {
        if (payload.size < 8) return null
        val sample = String(payload, 0, minOf(payload.size, 2048), Charsets.ISO_8859_1)
        if (!sample.contains("\r\n\r\n")) return null
        val firstLine = sample.substringBefore("\r\n")
        val request = Regex("^(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS) ([^ ]+) HTTP/1\\.[01]$").matchEntire(firstLine)
        if (request != null) {
            val path = request.groupValues[2].substringBefore('?')
                .replace(Regex("(?i)[0-9a-f]{32,}"), "[id]")
                .replace(Regex("(?i)[0-9a-f]{8}-[0-9a-f-]{27,}"), "[id]")
                .replace(Regex("/[0-9]{7,}(?=/|$)"), "/[id]")
                .replace(Regex("(?i)/[A-Za-z0-9_-]{24,}(?=/|$)"), "/[redacted]")
            val host = sample.lineSequence().firstOrNull { it.startsWith("Host:", true) }
                ?.substringAfter(':')?.trim()?.take(255)
            return PayloadDetails("http_cleartext_request_metadata",
                httpMethod = request.groupValues[1],
                httpPath = path.take(512),
                httpHost = host)
        }
        val response = Regex("^HTTP/1\\.[01] ([0-9]{3})(?: |$)").find(firstLine)
        if (response != null) {
            return PayloadDetails("http_cleartext_response_metadata",
                httpStatus = response.groupValues[1].toIntOrNull())
        }
        return null
    }

    private fun parseDnsQuestion(payload: ByteArray): String? {
        if (payload.size < 17 || u16(payload, 4) < 1) return null
        var offset = 12
        val labels = ArrayList<String>()
        while (offset < payload.size) {
            val length = u8(payload, offset++)
            if (length == 0) break
            if (length > 63 || offset + length > payload.size) return null
            val label = String(payload, offset, length, Charsets.US_ASCII)
            if (label.any { it.code < 33 || it.code > 126 }) return null
            labels.add(label)
            offset += length
            if (labels.size > 32) return null
        }
        if (labels.isEmpty() || offset + 4 > payload.size) return null
        return labels.map { if (it.length >= 24) "[id]" else it }.joinToString(".").take(253)
    }

    private fun parseTlsClientHelloSni(payload: ByteArray): String? {
        if (payload.size < 9 || u8(payload, 5) != 1) return null
        val recordLength = u16(payload, 3)
        val handshakeLength = (u8(payload, 6) shl 16) or (u8(payload, 7) shl 8) or u8(payload, 8)
        if (recordLength + 5 > payload.size || handshakeLength + 9 > payload.size) return null
        var offset = 9
        if (offset + 34 > payload.size) return null
        offset += 34
        if (offset >= payload.size) return null
        val sessionLength = u8(payload, offset++)
        offset += sessionLength
        if (offset + 2 > payload.size) return null
        val cipherLength = u16(payload, offset)
        offset += 2 + cipherLength
        if (offset >= payload.size) return null
        val compressionLength = u8(payload, offset++)
        offset += compressionLength
        if (offset + 2 > payload.size) return null
        val extensionsLength = u16(payload, offset)
        offset += 2
        val extensionsEnd = minOf(payload.size, offset + extensionsLength)
        while (offset + 4 <= extensionsEnd) {
            val type = u16(payload, offset)
            val length = u16(payload, offset + 2)
            offset += 4
            if (offset + length > extensionsEnd) return null
            if (type == 0 && length >= 5) {
                var sniOffset = offset + 2
                val listEnd = minOf(offset + length, sniOffset + u16(payload, offset))
                while (sniOffset + 3 <= listEnd) {
                    val nameType = u8(payload, sniOffset++)
                    val nameLength = u16(payload, sniOffset)
                    sniOffset += 2
                    if (sniOffset + nameLength > listEnd) return null
                    if (nameType == 0) {
                        val name = String(payload, sniOffset, nameLength, Charsets.US_ASCII)
                        return name.takeIf { it.length <= 253 && it.matches(Regex("(?i)[a-z0-9.-]+")) }
                    }
                    sniOffset += nameLength
                }
            }
            offset += length
        }
        return null
    }

    private fun candidateLengthPrefix(payload: ByteArray): Int? {
        if (payload.size >= 4) {
            val be32 = u32(payload, 0)
            val le32 = ((u8(payload, 3).toLong() shl 24) or
                (u8(payload, 2).toLong() shl 16) or
                (u8(payload, 1).toLong() shl 8) or u8(payload, 0).toLong())
            if (be32 in 1..MAX_TCP_CLASSIFY_BYTES.toLong() && be32 <= payload.size - 4L) return 4
            if (le32 in 1..MAX_TCP_CLASSIFY_BYTES.toLong() && le32 <= payload.size - 4L) return 4
        }
        if (payload.size >= 2) {
            val be16 = u16(payload, 0)
            val le16 = (u8(payload, 1) shl 8) or u8(payload, 0)
            if (be16 in 1..MAX_TCP_CLASSIFY_BYTES && be16 <= payload.size - 2) return 2
            if (le16 in 1..MAX_TCP_CLASSIFY_BYTES && le16 <= payload.size - 2) return 2
        }
        return null
    }

    private fun ipAddress(bytes: ByteArray, offset: Int, size: Int): String? =
        runCatching { InetAddress.getByAddress(bytes.copyOfRange(offset, offset + size)).hostAddress }.getOrNull()

    private fun u8(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xff
    private fun u16(bytes: ByteArray, offset: Int): Int = (u8(bytes, offset) shl 8) or u8(bytes, offset + 1)
    private fun u32(bytes: ByteArray, offset: Int): Long = (u8(bytes, offset).toLong() shl 24) or
        (u8(bytes, offset + 1).toLong() shl 16) or (u8(bytes, offset + 2).toLong() shl 8) or
        u8(bytes, offset + 3).toLong()

    companion object {
        private const val PACKET_RECORD_HEADER = 4
        private const val FLAG_TRUNCATED = 1
        private const val DIRECTION_GAME_TO_NETWORK = 0
        private const val DIRECTION_NETWORK_TO_GAME = 1
        private const val IP_TCP = 6
        private const val IP_UDP = 17
        private const val IPV6_FRAGMENT = 44
        private const val IPV6_AH = 51
        private val IPV6_EXTENSION_HEADERS = setOf(0, 43, 44, 51, 60)
        private const val MAX_FLOWS = 64
        private const val MAX_TCP_CLASSIFY_BYTES = 16 * 1024
        private const val STREAM_IDLE_WIPE_MS = 30_000L
        private const val FLOW_IDLE_TTL_MS = 300_000L
    }
}
