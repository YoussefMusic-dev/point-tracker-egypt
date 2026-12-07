package com.pointtracker.egypt

import com.pointtracker.egypt.data.map.MapTile
import com.pointtracker.egypt.data.map.TileCodec
import com.pointtracker.egypt.data.map.TileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Checks the Kotlin decoder against the byte layout the Python pipeline writes
 * (tools/build_packages.py, documented in TileFormat).
 */
class TileCodecTest {

    private class Writer {
        val out = ByteArrayOutputStream()

        fun int(v: Int) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }

        fun long(v: Long) {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        }

        fun short(v: Int) {
            out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array())
        }

        fun byte(v: Int) {
            out.write(v and 0xFF)
        }

        fun utf8(text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            short(bytes.size)
            out.write(bytes)
        }
    }

    private fun sampleTile(): ByteArray {
        val w = Writer()
        w.int(TileFormat.MAGIC)
        w.int(TileFormat.VERSION)
        w.int(600)   // tileX for 30.0 E
        w.int(600)   // tileY for 30.0 N
        w.int(2)     // nodes
        w.int(1)     // edges
        w.int(1)     // lines
        w.int(1)     // polys
        w.int(1)     // pois
        w.int(1)     // names
        w.utf8("Talaat Harb")
        // nodes
        w.long(101L); w.int(300_444_000); w.int(312_357_000)
        w.long(102L); w.int(300_444_500); w.int(312_357_500)
        // edge: from, to, length in decimetres, flags, name index
        w.int(0); w.int(1); w.short(70); w.byte(TileFormat.FLAG_FOOT or TileFormat.FLAG_ACCESSIBLE); w.short(0)
        // line: class, name, point count, points
        w.byte(TileFormat.LINE_FOOTWAY); w.short(0); w.short(2)
        w.int(300_444_000); w.int(312_357_000)
        w.int(300_444_500); w.int(312_357_500)
        // polygon: class, name, point count, points
        w.byte(TileFormat.POLY_BUILDING); w.short(TileFormat.NO_NAME); w.short(3)
        w.int(300_444_000); w.int(312_357_000)
        w.int(300_444_100); w.int(312_357_000)
        w.int(300_444_100); w.int(312_357_100)
        // poi: kind, name, lat, lon
        w.byte(TileFormat.POI_ENTRANCE); w.short(0); w.int(300_444_200); w.int(312_357_200)
        return w.out.toByteArray()
    }

    @Test
    fun decodesEverySection() {
        val tile: MapTile = TileCodec.decode(sampleTile())
        assertEquals(600, tile.x)
        assertEquals(600, tile.y)
        assertEquals(listOf("Talaat Harb"), tile.names)
        assertEquals(2, tile.nodes.size)
        assertEquals(30.0444, tile.nodes[0].lat, 1e-9)
        assertEquals(31.2357, tile.nodes[0].lon, 1e-9)
        assertEquals(101L, tile.nodes[0].osmId)
        assertEquals(1, tile.edges.size)
        assertEquals(0, tile.edges[0].from)
        assertEquals(1, tile.edges[0].to)
        assertEquals(7.0, tile.edges[0].lengthM, 1e-9)
        assertTrue(tile.edges[0].footAllowed)
        assertTrue(tile.edges[0].accessible)
        assertEquals("Talaat Harb", tile.name(tile.edges[0].nameIndex))
        assertEquals(1, tile.lines.size)
        assertEquals(TileFormat.LINE_FOOTWAY, tile.lines[0].cls)
        assertEquals(4, tile.lines[0].points.size)
        assertEquals(30.04445, tile.lines[0].points[2], 1e-9)
        assertEquals(1, tile.polys.size)
        assertEquals(TileFormat.POLY_BUILDING, tile.polys[0].cls)
        assertEquals(6, tile.polys[0].points.size)
        assertEquals(null, tile.name(tile.polys[0].nameIndex))
        assertEquals(1, tile.pois.size)
        assertEquals(TileFormat.POI_ENTRANCE, tile.pois[0].kind)
        assertEquals(30.04442, tile.pois[0].lat, 1e-9)
    }

    @Test
    fun tileBoundsComeFromIndices() {
        val tile = TileCodec.decode(sampleTile())
        assertEquals(30.0, tile.minLat, 1e-12)
        assertEquals(30.05, tile.maxLat, 1e-12)
        assertEquals(30.0, tile.minLon, 1e-12)
        assertEquals(30.05, tile.maxLon, 1e-12)
    }

    @Test
    fun tileIndexFromCoordinate() {
        assertEquals(600, TileFormat.tileX(30.0))
        assertEquals(600, TileFormat.tileY(30.0))
        assertEquals(601, TileFormat.tileX(30.05))
        assertEquals(599, TileFormat.tileY(29.999))
        assertEquals("tiles/600_600.bin", TileFormat.tileName(600, 600))
    }

    @Test
    fun wrongMagicIsRefused() {
        val bytes = sampleTile()
        bytes[0] = 0
        try {
            TileCodec.decode(bytes)
            fail("a file that is not a tile must not decode")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("magic"))
        }
    }

    @Test
    fun truncatedFileIsRefused() {
        val bytes = sampleTile()
        try {
            TileCodec.decode(bytes.copyOf(bytes.size - 5))
            fail("a truncated tile must not decode")
        } catch (expected: Exception) {
            // any exception is acceptable; the point is that it never yields a half tile
        }
    }
}
