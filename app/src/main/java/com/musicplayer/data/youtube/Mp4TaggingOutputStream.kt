package com.musicplayer.data.youtube

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer

/** iTunes-style tags written into an M4A. */
class Mp4Tags(
    val title: String,
    val artist: String,
    val album: String,
    /** JPEG bytes for the cover ("poster"), or null for none. */
    val coverJpeg: ByteArray? = null,
)

/**
 * An [OutputStream] filter that adds [tags] (title, artist, album, cover art) to an MP4/M4A
 * file while it is being written, without a second pass over the file.
 *
 * Top-level boxes stream straight through; only the `moov` box (small — it holds the
 * index, not the audio) is buffered and rewritten with a `udta/meta/ilst` box appended.
 * If the moov sits before the audio data, absolute chunk offsets (`stco`/`co64`) are
 * shifted by the size added. Fragmented MP4 (what YouTube serves) uses relative offsets,
 * so nothing else changes.
 *
 * Anything unexpected (not an MP4, malformed box) falls back to passing bytes through
 * unchanged, so tagging can never corrupt a download — at worst the file has no tags.
 *
 * Call [finish] after the last write. [close] calls it and closes the wrapped stream.
 */
class Mp4TaggingOutputStream(
    private val out: OutputStream,
    tags: Mp4Tags,
) : OutputStream() {

    private enum class State { HEADER, PASS, MOOV, PASS_ALL }

    private val udta: ByteArray = buildUdta(tags)
    private var state = State.HEADER
    private val header = ByteArray(16)
    private var headerLen = 0
    private var remaining = 0L          // bytes left in the current box (PASS / MOOV)
    private var moov: ByteArrayOutputStream? = null
    private var moovStart = 0L
    private var position = 0L           // input bytes consumed so far
    private var finished = false

    /** True once tags were successfully inserted (for tests / diagnostics). */
    var tagged = false
        private set

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var i = off
        val end = off + len
        while (i < end) {
            when (state) {
                State.PASS_ALL -> {
                    out.write(b, i, end - i)
                    position += end - i
                    i = end
                }
                State.PASS -> {
                    val n = minOf(remaining, (end - i).toLong()).toInt()
                    out.write(b, i, n)
                    i += n; position += n; remaining -= n
                    if (remaining == 0L) state = State.HEADER
                }
                State.MOOV -> {
                    val n = minOf(remaining, (end - i).toLong()).toInt()
                    moov!!.write(b, i, n)
                    i += n; position += n; remaining -= n
                    if (remaining == 0L) finishMoov()
                }
                State.HEADER -> {
                    val need = if (headerLen >= 8 && readInt(header, 0) == 1) 16 else 8
                    val n = minOf(need - headerLen, end - i)
                    System.arraycopy(b, i, header, headerLen, n)
                    headerLen += n; i += n; position += n
                    if (headerLen == need && (need == 16 || readInt(header, 0) != 1)) onHeader()
                }
            }
        }
    }

    private fun onHeader() {
        val size32 = readInt(header, 0).toLong() and 0xFFFFFFFFL
        val type = String(header, 4, 4, Charsets.ISO_8859_1)
        val size = if (size32 == 1L) ByteBuffer.wrap(header, 8, 8).long else size32
        val hLen = headerLen
        headerLen = 0

        val looksValid = type.all { it.code in 0x20..0x7E || it == '©' } &&
            (size32 == 0L || size >= hLen)
        if (!looksValid || size32 == 0L || tagged) {
            // Not MP4 / box runs to end of file / already done: stream the rest untouched.
            out.write(header, 0, hLen)
            state = State.PASS_ALL
            return
        }
        if (type == "moov" && size <= MAX_MOOV_BYTES) {
            moovStart = position - hLen
            moov = ByteArrayOutputStream(size.toInt()).apply { write(header, 0, hLen) }
            remaining = size - hLen
            state = State.MOOV
            if (remaining == 0L) finishMoov()
        } else {
            out.write(header, 0, hLen)
            remaining = size - hLen
            state = if (remaining == 0L) State.HEADER else State.PASS
        }
    }

    private fun finishMoov() {
        val original = moov!!.toByteArray()
        moov = null
        val rewritten = runCatching { rewriteMoov(original, moovStart, udta) }.getOrNull()
        if (rewritten != null) {
            out.write(rewritten)
            tagged = true
        } else {
            out.write(original)
        }
        state = State.PASS_ALL
    }

    /** Flushes anything still buffered (e.g. a truncated file). Does not close [out]. */
    fun finish() {
        if (finished) return
        finished = true
        when (state) {
            State.HEADER -> if (headerLen > 0) out.write(header, 0, headerLen)
            State.MOOV -> moov?.let { out.write(it.toByteArray()) }
            else -> Unit
        }
        out.flush()
    }

    override fun flush() = out.flush()

    override fun close() {
        finish()
        out.close()
    }

    companion object {
        private const val MAX_MOOV_BYTES = 32L * 1024 * 1024
        private val CONTAINERS = setOf("trak", "mdia", "minf", "stbl")

        /** Returns the new moov bytes, or null if the box can't be safely rewritten. */
        internal fun rewriteMoov(moov: ByteArray, moovStart: Long, udta: ByteArray): ByteArray? {
            val hLen = if (readInt(moov, 0) == 1) 16 else 8
            val children = parseChildren(moov, hLen, moov.size) ?: return null

            val kept = children.filter { it.type != "udta" } // replaced by ours
            val newSize = 8L + kept.sumOf { it.size.toLong() } + udta.size
            if (newSize > Int.MAX_VALUE) return null
            val delta = newSize - moov.size
            val moovEnd = moovStart + moov.size

            // Shift absolute chunk offsets that point past the moov (moov-first layout).
            val copy = moov.copyOf()
            for (child in kept) {
                if (!shiftChunkOffsets(copy, child, moovEnd, delta)) return null
            }

            val result = ByteArrayOutputStream(newSize.toInt())
            result.write(intBytes(newSize.toInt()))
            result.write("moov".toByteArray(Charsets.ISO_8859_1))
            for (child in kept) result.write(copy, child.offset, child.size)
            result.write(udta)
            return result.toByteArray()
        }

        private class Box(val type: String, val offset: Int, val size: Int, val headerLen: Int)

        private fun parseChildren(data: ByteArray, from: Int, to: Int): List<Box>? {
            val boxes = mutableListOf<Box>()
            var p = from
            while (p + 8 <= to) {
                val size32 = readInt(data, p).toLong() and 0xFFFFFFFFL
                val type = String(data, p + 4, 4, Charsets.ISO_8859_1)
                val (size, hLen) = when (size32) {
                    0L -> (to - p).toLong() to 8
                    1L -> {
                        if (p + 16 > to) return null
                        ByteBuffer.wrap(data, p + 8, 8).long to 16
                    }
                    else -> size32 to 8
                }
                if (size < hLen || p + size > to) return null
                boxes += Box(type, p, size.toInt(), hLen)
                p += size.toInt()
            }
            return if (p == to) boxes else null
        }

        private fun shiftChunkOffsets(data: ByteArray, box: Box, threshold: Long, delta: Long): Boolean {
            when (box.type) {
                in CONTAINERS -> {
                    val kids = parseChildren(data, box.offset + box.headerLen, box.offset + box.size)
                        ?: return false
                    return kids.all { shiftChunkOffsets(data, it, threshold, delta) }
                }
                "stco", "co64" -> {
                    if (delta == 0L) return true
                    val body = box.offset + box.headerLen + 4 // skip version/flags
                    val count = readInt(data, body)
                    val wide = box.type == "co64"
                    val entrySize = if (wide) 8 else 4
                    if (count < 0 || body + 4 + count.toLong() * entrySize > box.offset + box.size) return false
                    val buf = ByteBuffer.wrap(data)
                    for (k in 0 until count) {
                        val at = body + 4 + k * entrySize
                        if (wide) {
                            val v = buf.getLong(at)
                            if (v >= threshold) buf.putLong(at, v + delta)
                        } else {
                            val v = buf.getInt(at).toLong() and 0xFFFFFFFFL
                            if (v >= threshold) {
                                val nv = v + delta
                                if (nv > 0xFFFFFFFFL) return false
                                buf.putInt(at, nv.toInt())
                            }
                        }
                    }
                    return true
                }
                else -> return true
            }
        }

        // ── udta/meta/ilst builder ─────────────────────────────────────────

        internal fun buildUdta(tags: Mp4Tags): ByteArray {
            val items = buildList {
                add(textItem("©nam", tags.title))
                add(textItem("©ART", tags.artist))
                add(textItem("aART", tags.artist))
                add(textItem("©alb", tags.album))
                tags.coverJpeg?.let { add(item("covr", dataBox(DATA_TYPE_JPEG, it))) }
            }
            val hdlr = box(
                "hdlr",
                ByteArray(4),                     // version + flags
                ByteArray(4),                     // pre_defined
                "mdirappl".toByteArray(Charsets.ISO_8859_1),
                ByteArray(8),                     // reserved
                ByteArray(1),                     // empty name
            )
            val ilst = box("ilst", *items.toTypedArray())
            val meta = box("meta", ByteArray(4), hdlr, ilst) // meta is a full box
            return box("udta", meta)
        }

        private const val DATA_TYPE_UTF8 = 1
        private const val DATA_TYPE_JPEG = 13

        private fun textItem(type: String, value: String) =
            item(type, dataBox(DATA_TYPE_UTF8, value.toByteArray(Charsets.UTF_8)))

        private fun item(type: String, data: ByteArray) = box(type, data)

        private fun dataBox(dataType: Int, value: ByteArray) =
            box("data", intBytes(dataType), ByteArray(4) /* locale */, value)

        private fun box(type: String, vararg parts: ByteArray): ByteArray {
            val size = 8 + parts.sumOf { it.size }
            val out = ByteArrayOutputStream(size)
            out.write(intBytes(size))
            out.write(type.toByteArray(Charsets.ISO_8859_1)) // '©' → 0xA9
            parts.forEach { out.write(it) }
            return out.toByteArray()
        }

        private fun intBytes(v: Int) = ByteBuffer.allocate(4).putInt(v).array()

        private fun readInt(b: ByteArray, at: Int): Int = ByteBuffer.wrap(b, at, 4).int
    }
}
