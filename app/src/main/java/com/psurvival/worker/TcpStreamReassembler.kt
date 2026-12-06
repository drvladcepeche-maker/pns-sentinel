package com.psurvival.worker

import java.util.TreeMap

/**
 * Bounded per-direction TCP stream assembler. It handles retransmission overlap
 * and out-of-order segments within a 32-segment window. Sequence numbers are
 * compared modulo 2^32. The caller must wipe snapshots after protocol parsing.
 */
internal class TcpStreamReassembler(
    private val maxStreamBytes: Int = 16 * 1024,
    private val maxPendingSegments: Int = 32
) {
    private val buffer = ByteArray(maxStreamBytes)
    private val pending = TreeMap<Long, ByteArray>()
    private var buffered = 0
    private var expectedSequence: Long? = null
    private var completed = false
    private var changed = false

    @Synchronized
    fun append(sequence: Long, syn: Boolean, payload: ByteArray): ByteArray? {
        if (completed) return null
        val payloadSequence = (sequence + if (syn) 1L else 0L) and SEQUENCE_MASK
        if (expectedSequence == null) expectedSequence = payloadSequence
        if (payload.isEmpty()) return null

        val expected = expectedSequence ?: payloadSequence
        val forwardDistance = (payloadSequence - expected) and SEQUENCE_MASK
        if (forwardDistance in 1L until HALF_SEQUENCE_SPACE) {
            if (!pending.containsKey(payloadSequence) && pending.size < maxPendingSegments) {
                pending[payloadSequence] = payload.copyOf()
            } else if (pending.size >= maxPendingSegments) {
                val oldest = pending.pollFirstEntry()
                oldest?.value?.fill(0)
                pending[payloadSequence] = payload.copyOf()
            }
            return null
        }

        val overlap = if (forwardDistance == 0L) 0L else (expected - payloadSequence) and SEQUENCE_MASK
        if (overlap >= payload.size.toLong()) return null
        appendBytes(payload, overlap.toInt())
        expectedSequence = (expected + (payload.size.toLong() - overlap)) and SEQUENCE_MASK
        drainContiguousPending()
        return if (changed && buffered > 0) buffer.copyOf(buffered).also { changed = false } else null
    }

    @Synchronized
    fun size(): Int = buffered

    @Synchronized
    fun clear() {
        buffer.fill(0)
        pending.values.forEach { it.fill(0) }
        pending.clear()
        buffered = 0
        expectedSequence = null
        changed = false
        completed = true
    }

    private fun appendBytes(source: ByteArray, start: Int) {
        if (start >= source.size || buffered >= maxStreamBytes) return
        val count = minOf(source.size - start, maxStreamBytes - buffered)
        source.copyInto(buffer, buffered, start, start + count)
        buffered += count
        changed = count > 0
        if (buffered >= maxStreamBytes) completed = true
    }

    private fun drainContiguousPending() {
        while (true) {
            val expected = expectedSequence ?: return
            val segment = pending.remove(expected) ?: return
            if (buffered >= maxStreamBytes) {
                segment.fill(0)
                completed = true
                return
            }
            appendBytes(segment, 0)
            expectedSequence = (expected + segment.size) and SEQUENCE_MASK
            segment.fill(0)
            if (completed) return
        }
    }

    companion object {
        private const val SEQUENCE_MASK = 0xffff_ffffL
        private const val HALF_SEQUENCE_SPACE = 0x8000_0000L
    }
}
