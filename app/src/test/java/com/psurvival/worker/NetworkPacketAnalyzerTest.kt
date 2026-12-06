package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPacketAnalyzerTest {
    @Test
    fun parsesDnsQueryWithoutRetainingRawPayload() {
        val dns = byteArrayOf(
            0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x03, 'a'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(),
            0x07, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x01, 0x00, 0x01
        )
        val analyzer = NetworkPacketAnalyzer()
        val batch = packed(ipv4Udp(53000, 53, dns))
        assertEquals(1, analyzer.consumePackedBatch(batch, 1_000L))
        assertTrue(batch.all { it == 0.toByte() })
        val event = analyzer.drainObservations(2_000L).single()
        assertEquals("dns_query", event.getString("payload_classification"))
        assertEquals("api.example.com", event.getString("dns_query"))
        assertFalse(event.toString().contains("payload_bytes"))
    }

    @Test
    fun extractsHttpMetadataButNeverExportsAuthorizationOrQuerySecrets() {
        val http = ("GET /v1/status?access_token=do-not-export HTTP/1.1\r\n" +
            "Host: api.example.com\r\n" +
            "Authorization: Bearer do-not-export-this\r\n" +
            "Cookie: session=private-value\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        val analyzer = NetworkPacketAnalyzer()
        assertEquals(1, analyzer.consumePackedBatch(packed(ipv4Tcp(49152, 80, http)), 3_000L))
        val event = analyzer.drainObservations(4_000L).single()
        assertEquals("http_cleartext_request_metadata", event.getString("payload_classification"))
        assertEquals("GET", event.getString("http_method"))
        assertEquals("/v1/status", event.getString("http_path_without_query"))
        assertEquals("api.example.com", event.getString("http_host"))
        assertFalse(event.toString().contains("do-not-export"))
        assertFalse(event.toString().contains("private-value"))
    }

    @Test
    fun reassemblesSegmentedHttpHeadersBeforeRedactedClassification() {
        val request = ("GET /v1/status?access_token=do-not-export HTTP/1.1\r\n" +
            "Host: api.example.com\r\n" +
            "Authorization: Bearer do-not-export-this\r\n" +
            "Cookie: session=private-value\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        val split = request.size / 2
        val analyzer = NetworkPacketAnalyzer()
        val first = packed(ipv4Tcp(49152, 80, request.copyOfRange(0, split), sequence = 100L, syn = true))
        val second = packed(ipv4Tcp(49152, 80, request.copyOfRange(split, request.size), sequence = 101L + split))
        assertEquals(1, analyzer.consumePackedBatch(first, 7_000L))
        assertEquals(1, analyzer.consumePackedBatch(second, 7_100L))
        val event = analyzer.drainObservations(8_000L).single()
        assertEquals("http_cleartext_request_metadata", event.getString("payload_classification"))
        assertEquals("api.example.com", event.getString("http_host"))
        assertEquals("/v1/status", event.getString("http_path_without_query"))
        assertFalse(event.toString().contains("do-not-export"))
        assertFalse(event.toString().contains("private-value"))
        assertTrue(first.all { it == 0.toByte() })
        assertTrue(second.all { it == 0.toByte() })
    }

    @Test
    @Test
    fun keepsOutOfOrderTcpStreamExplicitlyPendingAfterWipingSegmentBuffer() {
        val analyzer = NetworkPacketAnalyzer()
        val syn = packed(ipv4Tcp(49152, 80, byteArrayOf(), sequence = 100L, syn = true))
        val outOfOrder = packed(ipv4Tcp(49152, 80, "world".toByteArray(), sequence = 106L))
        assertEquals(1, analyzer.consumePackedBatch(syn, 4_500L))
        assertEquals(1, analyzer.consumePackedBatch(outOfOrder, 4_600L))
        assertTrue(syn.all { it == 0.toByte() })
        assertTrue(outOfOrder.all { it == 0.toByte() })
        val event = analyzer.drainObservations(5_000L).single()
        assertEquals("tcp_stream_pending", event.getString("payload_classification"))
        assertFalse(event.toString().contains("world"))
    }

    @Test
    fun extractsTlsClientHelloServerNameWithoutRetainingHandshake() {
        val serverName = "puzzles-config.37games.com".toByteArray(Charsets.US_ASCII)
        val sniEntry = byteArrayOf(0) + u16Bytes(serverName.size) + serverName
        val sniList = u16Bytes(sniEntry.size) + sniEntry
        val sniExtension = u16Bytes(0) + u16Bytes(sniList.size) + sniList
        val extensions = sniExtension
        val body = byteArrayOf(3, 3) + ByteArray(32) + byteArrayOf(0) +
            u16Bytes(2) + byteArrayOf(0x13, 0x01) + byteArrayOf(1, 0) +
            u16Bytes(extensions.size) + extensions
        val handshake = byteArrayOf(
            1,
            (body.size ushr 16).toByte(),
            (body.size ushr 8).toByte(),
            body.size.toByte()
        ) + body
        val tlsRecord = byteArrayOf(0x16, 3, 1) + u16Bytes(handshake.size) + handshake
        val analyzer = NetworkPacketAnalyzer()
        val batch = packed(ipv4Tcp(49152, 443, tlsRecord))
        assertEquals(1, analyzer.consumePackedBatch(batch, 5_000L))
        assertTrue(batch.all { it == 0.toByte() })
        val event = analyzer.drainObservations(6_000L).single()
        assertEquals("tls_client_hello", event.getString("payload_classification"))
        assertEquals("puzzles-config.37games.com", event.getString("tls_sni"))
        assertFalse(event.toString().contains("handshake"))
    }

    private fun u16Bytes(value: Int): ByteArray =
        byteArrayOf((value ushr 8).toByte(), value.toByte())

    private fun packed(packet: ByteArray): ByteArray {
        val result = ByteArray(4 + packet.size)
        result[0] = 0 // game -> network
        result[1] = 0
        result[2] = (packet.size ushr 8).toByte()
        result[3] = packet.size.toByte()
        packet.copyInto(result, 4)
        return result
    }

    private fun ipv4Udp(sourcePort: Int, destinationPort: Int, payload: ByteArray): ByteArray {
        val packet = ByteArray(20 + 8 + payload.size)
        packet[0] = 0x45
        put16(packet, 2, packet.size)
        packet[8] = 64
        packet[9] = 17
        packet[12] = 10; packet[13] = 0; packet[14] = 0; packet[15] = 2
        packet[16] = 1; packet[17] = 1; packet[18] = 1; packet[19] = 1
        put16(packet, 20, sourcePort)
        put16(packet, 22, destinationPort)
        put16(packet, 24, 8 + payload.size)
        payload.copyInto(packet, 28)
        return packet
    }

    private fun ipv4Tcp(
        sourcePort: Int,
        destinationPort: Int,
        payload: ByteArray,
        sequence: Long = 0L,
        syn: Boolean = false
    ): ByteArray {
        val packet = ByteArray(20 + 20 + payload.size)
        packet[0] = 0x45
        put16(packet, 2, packet.size)
        packet[8] = 64
        packet[9] = 6
        packet[12] = 10; packet[13] = 0; packet[14] = 0; packet[15] = 2
        packet[16] = 93; packet[17] = 184.toByte(); packet[18] = 216.toByte(); packet[19] = 34
        put16(packet, 20, sourcePort)
        put16(packet, 22, destinationPort)
        packet[24] = (sequence ushr 24).toByte()
        packet[25] = (sequence ushr 16).toByte()
        packet[26] = (sequence ushr 8).toByte()
        packet[27] = sequence.toByte()
        packet[32] = 0x50
        packet[33] = (if (syn) 0x1a else 0x18).toByte()
        payload.copyInto(packet, 40)
        return packet
    }

    private fun put16(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 8).toByte()
        target[offset + 1] = value.toByte()
    }
}
