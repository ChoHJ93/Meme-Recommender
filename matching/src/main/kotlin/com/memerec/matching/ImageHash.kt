package com.memerec.matching

/**
 * Finds images that look the same even when the files differ (other resolution, re-saved, other format).
 * Each image gets a 256-bit fingerprint from its brightness pattern; similar images differ in few bits.
 * The grid is fine enough that the same picture with a different caption usually lands further apart.
 */
object ImageHash {

    /** The image must be reduced to this many grey cells before hashing. */
    const val WIDTH = 17
    const val HEIGHT = 16

    private const val BITS = (WIDTH - 1) * HEIGHT
    private const val HEX_LENGTH = BITS / 4

    /**
     * Fingerprints at most this many bits apart (of 256) are treated as the same picture.
     * Measured on sample memes: resized or re-saved copies were 0-6 apart,
     * the same drawing with a different caption 11 or more.
     */
    const val MAX_DISTANCE = 8

    /**
     * [gray] holds WIDTH x HEIGHT brightness values, row by row.
     * One bit per neighbouring pair (is the left one brighter?), returned as hex.
     */
    fun differenceHash(gray: IntArray): String {
        require(gray.size == WIDTH * HEIGHT)
        val sb = StringBuilder(HEX_LENGTH)
        var nibble = 0
        var filled = 0
        for (y in 0 until HEIGHT) {
            for (x in 0 until WIDTH - 1) {
                nibble = nibble shl 1
                if (gray[y * WIDTH + x] > gray[y * WIDTH + x + 1]) nibble = nibble or 1
                if (++filled == 4) {
                    sb.append(Character.forDigit(nibble, 16))
                    nibble = 0
                    filled = 0
                }
            }
        }
        return sb.toString()
    }

    fun distance(a: String, b: String): Int {
        require(a.length == b.length)
        var bits = 0
        for (i in a.indices) bits += Integer.bitCount(Character.digit(a[i], 16) xor Character.digit(b[i], 16))
        return bits
    }

    /**
     * Groups of image ids whose fingerprints are close. An image similar to any member joins the group.
     * Only groups of two or more are returned, in the order their first member appears.
     */
    fun groups(hashes: List<Pair<Long, String>>, maxDistance: Int = MAX_DISTANCE): List<List<Long>> {
        val parent = IntArray(hashes.size) { it }
        fun find(i: Int): Int {
            var r = i
            while (parent[r] != r) r = parent[r]
            var c = i
            while (parent[c] != r) { val next = parent[c]; parent[c] = r; c = next }
            return r
        }
        val packed = hashes.map { pack(it.second) }
        for (i in packed.indices) {
            for (j in i + 1 until packed.size) {
                if (distance(packed[i], packed[j]) <= maxDistance) {
                    val a = find(i); val b = find(j)
                    if (a != b) parent[maxOf(a, b)] = minOf(a, b)
                }
            }
        }
        val byRoot = LinkedHashMap<Int, MutableList<Long>>()
        for (i in hashes.indices) byRoot.getOrPut(find(i)) { ArrayList() }.add(hashes[i].first)
        return byRoot.values.filter { it.size >= 2 }
    }

    /** Hex to 64-bit words, so comparing thousands of images against each other stays fast. */
    private fun pack(hex: String): LongArray =
        LongArray((hex.length + 15) / 16) { i ->
            java.lang.Long.parseUnsignedLong(hex.substring(i * 16, minOf(hex.length, i * 16 + 16)), 16)
        }

    private fun distance(a: LongArray, b: LongArray): Int {
        var bits = 0
        for (i in a.indices) bits += java.lang.Long.bitCount(a[i] xor b[i])
        return bits
    }
}
