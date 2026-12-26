package id.photobooth

import java.io.OutputStream

/** Penulis GIF animasi: palet tetap 6x7x6 + dithering. Kotlin murni, tanpa library. */
object Gif {
    private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    fun write(o: OutputStream, w: Int, h: Int, frames: List<IntArray>, delayCs: Int) {
        fun short(v: Int) { o.write(v and 255); o.write(v shr 8 and 255) }
        o.write("GIF89a".toByteArray()); short(w); short(h); o.write(0xF7); o.write(0); o.write(0)
        for (i in 0 until 256) {
            if (i < 252) { o.write(i / 42 * 255 / 5); o.write(i / 6 % 7 * 255 / 6); o.write(i % 6 * 255 / 5) }
            else repeat(3) { o.write(0) }
        }
        // ulang terus
        o.write(0x21); o.write(0xFF); o.write(11); o.write("NETSCAPE2.0".toByteArray()); o.write(3); o.write(1); short(0); o.write(0)
        for (px in frames) {
            o.write(0x21); o.write(0xF9); o.write(4); o.write(0); short(delayCs); o.write(0); o.write(0)
            o.write(0x2C); short(0); short(0); short(w); short(h); o.write(0)
            val index = ByteArray(w * h)
            for (i in index.indices) {
                val c = px[i]
                val t = BAYER[(i / w and 3) * 4 + (i % w and 3)] * 16 + 8
                index[i] = (((c shr 16 and 255) * 5 + t) / 255 * 42 + ((c shr 8 and 255) * 6 + t) / 255 * 6 + ((c and 255) * 5 + t) / 255).toByte()
            }
            lzw(o, index)
        }
        o.write(0x3B)
    }

    private fun lzw(o: OutputStream, data: ByteArray) {
        val block = ByteArray(255)
        var used = 0
        var bits = 0
        var count = 0
        var size = 9
        var next = 258
        val dict = HashMap<Int, Int>()
        fun flush() { if (used > 0) { o.write(used); o.write(block, 0, used); used = 0 } }
        fun byte(v: Int) { block[used++] = v.toByte(); if (used == 255) flush() }
        fun emit(code: Int) {
            bits = bits or (code shl count); count += size
            while (count >= 8) { byte(bits and 255); bits = bits ushr 8; count -= 8 }
        }
        o.write(8)
        emit(256)
        var prefix = data[0].toInt() and 255
        for (i in 1 until data.size) {
            val k = data[i].toInt() and 255
            val key = prefix shl 8 or k
            val found = dict[key]
            if (found != null) { prefix = found; continue }
            emit(prefix)
            if (next < 4096) {
                if (next == 1 shl size && size < 12) size++
                dict[key] = next++
            } else {
                emit(256); dict.clear(); size = 9; next = 258
            }
            prefix = k
        }
        emit(prefix); emit(257)
        if (count > 0) byte(bits and 255)
        flush(); o.write(0)
    }
}
