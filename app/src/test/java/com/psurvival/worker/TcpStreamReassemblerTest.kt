package com.psurvival.worker

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TcpStreamReassemblerTest {
    @Test
    fun reassemblesOutOfOrderSegmentsAfterSyn() {
        val stream = TcpStreamReassembler()
        assertNull(stream.append(100L, true, byteArrayOf()))
        assertNull(stream.append(106L, false, "world".toByteArray()))
        val assembled = stream.append(101L, false, "hello".toByteArray())
        assertArrayEquals("helloworld".toByteArray(), assembled)
        assembled?.fill(0)
        assertEquals(10, stream.size())
    }

    @Test
    fun skipsRetransmittedOverlap() {
        val stream = TcpStreamReassembler()
        val first = stream.append(10L, false, "hello".toByteArray())
        first?.fill(0)
        val second = stream.append(12L, false, "llo world".toByteArray())
        assertArrayEquals("hello world".toByteArray(), second)
        second?.fill(0)
    }

    @Test
    fun mergesOverlappingOutOfOrderSegment() {
        val stream = TcpStreamReassembler()
        assertNull(stream.append(100L, false, byteArrayOf()))
        assertNull(stream.append(105L, false, "fghij".toByteArray()))
        val assembled = stream.append(100L, false, "abcdef".toByteArray())
        assertArrayEquals("abcdefghij".toByteArray(), assembled)
        assembled?.fill(0)
    }

    @Test
    fun resetWipesOldStreamAndAllowsFreshSequence() {
        val stream = TcpStreamReassembler()
        val first = stream.append(10L, false, "old-secret".toByteArray())
        first?.fill(0)
        stream.reset()
        val fresh = stream.append(900L, false, "new".toByteArray())
        assertArrayEquals("new".toByteArray(), fresh)
        fresh?.fill(0)
        assertEquals(3, stream.size())
    }

    @Test
    fun handlesSequenceNumberWrapAround() {
        val stream = TcpStreamReassembler()
        assertNull(stream.append(0xffff_fffeL, true, byteArrayOf()))
        assertNull(stream.append(1L, false, "cd".toByteArray()))
        val assembled = stream.append(0xffff_ffffL, false, "ab".toByteArray())
        assertArrayEquals("abcd".toByteArray(), assembled)
        assembled?.fill(0)
    }
}
