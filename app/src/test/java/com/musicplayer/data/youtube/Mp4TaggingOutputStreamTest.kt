package com.musicplayer.data.youtube

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class Mp4TaggingOutputStreamTest {

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val size = 8 + parts.sumOf { it.size }
        return ByteBuffer.allocate(size).putInt(size).put(type.toByteArray(Charsets.ISO_8859_1))
            .apply { parts.forEach { put(it) } }.array()
    }

    private fun int(v: Int) = ByteBuffer.allocate(4).putInt(v).array()

    /** ftyp + moov(trak/mdia/minf/stbl/stco → offset of mdat payload) + mdat. */
    private fun moovFirstFile(payload: ByteArray): ByteArray {
        val ftyp = box("ftyp", "M4A ".toByteArray(), int(0))
        fun build(offset: Int) = box("moov", box("mvhd", ByteArray(100)),
            box("trak", box("mdia", box("minf", box("stbl", box("stco", int(0), int(1), int(offset)))))))
        val moovSize = build(0).size
        val mdatPayloadOffset = ftyp.size + moovSize + 8
        return ftyp + build(mdatPayloadOffset) + box("mdat", payload)
    }

    private fun tag(input: ByteArray, tags: Mp4Tags, chunk: Int): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream()
        val s = Mp4TaggingOutputStream(out, tags)
        var p = 0
        while (p < input.size) {
            val n = minOf(chunk, input.size - p); s.write(input, p, n); p += n
        }
        s.finish()
        return out.toByteArray() to s.tagged
    }

    private fun topLevel(bytes: ByteArray): Map<String, Pair<Int, Int>> {
        val res = linkedMapOf<String, Pair<Int, Int>>()
        var p = 0
        while (p < bytes.size) {
            val size = ByteBuffer.wrap(bytes, p, 4).int
            res[String(bytes, p + 4, 4, Charsets.ISO_8859_1)] = p to size
            p += size
        }
        return res
    }

    private val tags = Mp4Tags("أغنية Song", "Artist", "Album", coverJpeg = byteArrayOf(1, 2, 3))
    private val payload = ByteArray(5000) { (it % 251).toByte() }

    @Test fun `adds tags and shifts chunk offsets, whatever the write sizes`() {
        val input = moovFirstFile(payload)
        val outputs = listOf(1, 3, 7, 64, 4096, input.size).map { tag(input, tags, it) }
        outputs.forEach { (bytes, tagged) ->
            assertTrue(tagged)
            assertArrayEquals(outputs.first().first, bytes) // chunking doesn't matter
        }
        val out = outputs.first().first
        val boxes = topLevel(out)
        assertEquals(listOf("ftyp", "moov", "mdat"), boxes.keys.toList())

        // mdat (the audio) is byte-for-byte unchanged
        val (mdatAt, mdatSize) = boxes.getValue("mdat")
        assertArrayEquals(payload, out.copyOfRange(mdatAt + 8, mdatAt + mdatSize))

        // stco still points at the start of the mdat payload after the moov grew
        val stco = String(out, Charsets.ISO_8859_1).indexOf("stco")
        assertEquals(mdatAt + 8, ByteBuffer.wrap(out, stco + 4 + 8, 4).int)

        // the metadata is there, UTF-8 intact
        val text = String(out, Charsets.UTF_8)
        assertTrue(text.contains("udta") && text.contains("ilst") && text.contains("أغنية Song"))
        assertTrue(String(out, Charsets.ISO_8859_1).contains("©ART"))
    }

    @Test fun `existing udta is replaced, not duplicated`() {
        val (once, _) = tag(moovFirstFile(payload), tags, 100)
        val (twice, _) = tag(once, tags, 100)
        assertEquals(once.size, twice.size)
        assertEquals(1, Regex("udta").findAll(String(twice, Charsets.ISO_8859_1)).count())
    }

    @Test fun `non-mp4 data passes through untouched`() {
        val junk = ByteArray(3000) { (it * 7).toByte() }
        val (out, tagged) = tag(junk, tags, 17)
        assertFalse(tagged)
        assertArrayEquals(junk, out)
    }

    @Test fun `truncated stream is flushed as-is`() {
        val input = moovFirstFile(payload).copyOf(60) // cut inside the moov
        val (out, tagged) = tag(input, tags, 9)
        assertFalse(tagged)
        assertArrayEquals(input, out)
    }
}
