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
    fun reset() {
        buffer.fill(0)
        pending.values.forEach { it.fill(0) }
        pending.clear()
        buffered = 0
        expectedSequence = null
        changed = false
        completed = false
    }

    @Synchronized
    fun clear() {
        reset()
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
            val exact = pending.remove(expected)
            if (exact != null) {
                if (buffered >= maxStreamBytes) {
                    exact.fill(0)
                    completed = true
                    return
                }
                appendBytes(exact, 0)
                expectedSequence = (expected + exact.size) and SEQUENCE_MASK
                exact.fill(0)
                if (completed) return
                continue
            }

            val overlapEntry = pending.entries.firstOrNull { entry ->
                val overlap = (expected - entry.key) and SEQUENCE_MASK
                overlap in 1L until HALF_SEQUENCE_SPACE && overlap < entry.value.size.toLong()
            }
            if (overlapEntry != null) {
                val segment = pending.remove(overlapEntry.key) ?: continue
                val overlap = ((expected - overlapEntry.key) and SEQUENCE_MASK).toInt()
                appendBytes(segment, overlap)
                expectedSequence = (expected + segment.size - overlap) and SEQUENCE_MASK
                segment.fill(0)
                if (completed) return
                continue
            }

            val staleKeys = pending.entries.filter { entry ->
                val overlap = (expected - entry.key) and SEQUENCE_MASK
                overlap in 1L until HALF_SEQUENCE_SPACE && overlap >= entry.value.size.toLong()
            }.map { it.key }
            staleKeys.forEach { key -> pending.remove(key)?.fill(0) }
            return
        }
    }

    companion object {
        private const val SEQUENCE_MASK = 0xffff_ffffL
        private const val HALF_SEQUENCE_SPACE = 0x8000_0000L
    }
}
