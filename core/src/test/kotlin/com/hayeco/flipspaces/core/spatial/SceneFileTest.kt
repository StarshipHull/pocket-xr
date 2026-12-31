package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Random

/** Finished scenes kept as files, and given back bit for bit. */
class SceneFileTest {
    private val key = SceneFile.keyOf(listOf("a", "b"), 4)

    /** Smooth like a sky, with every 7th band random bits: any value must come back, also what is no number. */
    private fun pixels(band: SceneFile.Band, i: Int): ByteArray {
        val out = ByteArray(band.bytes)
        if (i % 7 == 6) return out.also { Random(i.toLong()).nextBytes(it) }
        for (at in out.indices step 2) {
            val v = 0x3000 + (at / 64 + band.row * 3) % 900
            out[at] = v.toByte()
            out[at + 1] = (v shr 8).toByte()
        }
        return out
    }

    private fun written(bands: List<SceneFile.Band>) = ByteArrayOutputStream().also { o ->
        SceneFile.Writer(o, key).use { w ->
            bands.forEachIndexed { i, b -> w.write(b, pixels(b, i)) }
            w.finish()
        }
    }.toByteArray()

    private fun read(file: ByteArray, bands: List<SceneFile.Band>, k: String = key, check: (Int, ByteArray) -> Unit = { _, _ -> }) =
        SceneFile.Reader(ByteArrayInputStream(file), k).use { r ->
            bands.forEachIndexed { i, b -> ByteArray(b.bytes).also { r.read(b, it) }.let { check(i, it) } }
            r.finish()
        }

    @Test fun everyKindComesBackBitForBit() {
        for ((still, living) in listOf(true to false, false to true, false to false)) {
            val bands = SceneFile.bands(still, living)
            read(written(bands), bands) { i, got -> assertArrayEquals("$still $living band $i", pixels(bands[i], i), got) }
        }
    }

    @Test fun theBandsCoverEachPictureOnceAndTheLivingOnesComeFirst() {
        val bands = SceneFile.bands(still = false, living = true)
        for (p in listOf(SceneFile.Part.LIVING_FIRST, SceneFile.Part.LIVING_SECOND, SceneFile.Part.SKY)) {
            var row = 0
            for (b in bands.filter { it.part == p }) {
                assertEquals(row, b.row)
                row += b.rows
            }
            assertEquals(p.h, row)
        }
        assertEquals(SceneFile.Part.LIVING_FIRST, bands.first().part)
        assertEquals(WallpaperShelf.stillBytes, SceneFile.bands(still = true, living = false).sumOf { it.bytes.toLong() })
        assertTrue(bands.all { it.bytes <= SceneFile.largestBand })
    }

    @Test fun aFileCutShortDamagedOrOfAnotherVersionIsRefused() {
        val bands = SceneFile.bands(still = true, living = false)
        val file = written(bands)
        assertThrows(IOException::class.java) { read(file.copyOf(file.size - 9), bands) }
        assertThrows(IOException::class.java) { read(file.copyOf(file.size / 2), bands) }
        assertThrows(IOException::class.java) { read(ByteArray(0), bands) }
        assertThrows(IOException::class.java) { read(file, bands, SceneFile.keyOf(listOf("a", "c"), 4)) }
        val bad = file.copyOf().also { it[file.size / 2] = (it[file.size / 2] + 1).toByte() }
        assertThrows(IOException::class.java) { read(bad, bands) }
    }

    @Test fun anotherShaderOrTimetableIsAnotherKey() {
        assertEquals(key, SceneFile.keyOf(listOf("a", "b"), 4))
        for (other in listOf(SceneFile.keyOf(listOf("ab"), 4), SceneFile.keyOf(listOf("b", "a"), 4), SceneFile.keyOf(listOf("a", "b"), 2))) assertNotEquals(key, other)
    }

    @Test fun aRestoredLivingLayerGoesOnAsAMadeOneDoes() {
        val made = Wallpaper.LivingLayer(4)
        assertTrue(made.stillThere(0))
        while (!made.ready) made.step(0.016f, true)
        val restored = Wallpaper.LivingLayer(4).apply { restored() }
        assertTrue(restored.ready)
        repeat(1000) { assertEquals("frame $it", made.step(0.016f, true), restored.step(0.016f, true)) }
        assertEquals(made.timeS, restored.timeS, 0f)
        // By now the first picture has been drawn over.
        assertFalse(made.stillThere(0))
        Wallpaper.LivingLayer(0).apply { restored() }.let { assertTrue(it.ready && it.firstMade) }
    }

    @Test fun theFirstTwoPicturesStayLongEnoughToBeRead() {
        for (every in listOf(2, 4)) {
            val l = Wallpaper.LivingLayer(every)
            while (!l.ready) l.step(0.016f, true)
            var ms = 0
            while (l.stillThere(0)) { l.step(0.016f, true); ms += 16 }
            // Eight bands, a few frames each.
            assertTrue("every $every s: $ms ms", ms > 1500)
        }
    }
}
