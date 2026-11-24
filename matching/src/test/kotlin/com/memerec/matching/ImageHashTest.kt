package com.memerec.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageHashTest {

    private fun gray(f: (x: Int, y: Int) -> Int) =
        IntArray(ImageHash.WIDTH * ImageHash.HEIGHT) { f(it % ImageHash.WIDTH, it / ImageHash.WIDTH) }

    /** [hash] with its first [bits] bits flipped. */
    private fun flip(hash: String, bits: Int): String {
        val chars = hash.toCharArray()
        for (i in 0 until bits) {
            val at = i / 4
            chars[at] = Character.forDigit(Character.digit(chars[at], 16) xor (8 shr (i % 4)), 16)
        }
        return String(chars)
    }

    @Test fun samePatternGivesSameHashWhateverTheBrightness() {
        val dark = ImageHash.differenceHash(gray { x, y -> (x * 7 + y * 13) % 50 })
        val bright = ImageHash.differenceHash(gray { x, y -> (x * 7 + y * 13) % 50 + 100 })
        assertEquals(64, dark.length)
        assertEquals(dark, bright)
    }

    @Test fun oppositePatternsDifferInEveryBit() {
        val rising = ImageHash.differenceHash(gray { x, _ -> x * 10 })
        val falling = ImageHash.differenceHash(gray { x, _ -> 200 - x * 10 })
        assertEquals(256, ImageHash.distance(rising, falling))
    }

    @Test fun groupsCloseHashesAndLeavesOthersOut() {
        val base = ImageHash.differenceHash(gray { x, y -> (x * 31 + y * 17) % 97 })
        val far = ImageHash.differenceHash(gray { x, y -> (x * 5 + y * 41) % 89 })
        assertTrue(ImageHash.distance(base, far) > 60)
        val near = flip(base, 6)
        val chained = flip(base, 13) // 13 bits from base (too far), 7 from near: joins through near
        assertEquals(6, ImageHash.distance(base, near))
        assertEquals(7, ImageHash.distance(near, chained))
        val groups = ImageHash.groups(listOf(1L to base, 2L to near, 3L to far, 4L to chained))
        assertEquals(listOf(listOf(1L, 2L, 4L)), groups)
        assertTrue(ImageHash.groups(listOf(1L to base)).isEmpty())
    }
}
