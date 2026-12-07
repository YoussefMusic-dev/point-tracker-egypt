package com.pointtracker.egypt

import com.pointtracker.egypt.data.map.TileCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-check against a real tile written by the Python pipeline (tools/build_packages.py) from a
 * Monaco OpenStreetMap extract. This is the contract that matters: whatever Python writes, the app
 * must read.
 */
class PipelineTileTest {

    private fun tile() = TileCodec.decode(
        File("src/test/resources/tiles/monaco_148_875.bin").readBytes()
    )

    @Test
    fun realPipelineTileDecodesWithExpectedCounts() {
        val tile = tile()
        assertEquals(148, tile.x)
        assertEquals(875, tile.y)
        assertEquals(561, tile.nodes.size)
        assertEquals(565, tile.edges.size)
        assertEquals(86, tile.lines.size)
        assertEquals(53, tile.polys.size)
        assertEquals(3, tile.pois.size)
        assertEquals(31, tile.names.size)
    }

    @Test
    fun nodesStayInsideTheirTileOrJustOverTheEdge() {
        // A way that crosses a tile edge keeps its outside node so the geometry and the routing
        // graph stay continuous. The pipeline therefore allows a small margin, not an open door.
        val tile = tile()
        val margin = 0.01 // degrees, about 1.1 km
        var inside = 0
        for (node in tile.nodes) {
            val ok = node.lat >= tile.minLat - margin && node.lat <= tile.maxLat + margin &&
                node.lon >= tile.minLon - margin && node.lon <= tile.maxLon + margin
            assertTrue("node ${node.osmId} at ${node.lat},${node.lon} is far outside tile ${tile.x}_${tile.y}", ok)
            if (node.lat >= tile.minLat && node.lat <= tile.maxLat &&
                node.lon >= tile.minLon && node.lon <= tile.maxLon
            ) inside++
        }
        assertTrue("most nodes should be inside the tile", inside > tile.nodes.size * 0.9)
    }

    @Test
    fun routingGraphIsUsable() {
        val tile = tile()
        var foot = 0
        for (edge in tile.edges) {
            assertTrue("edge points at a missing node", edge.from in tile.nodes.indices && edge.to in tile.nodes.indices)
            assertTrue("edge length must be positive, got ${edge.lengthM}", edge.lengthM > 0.0)
            if (edge.footAllowed) foot++
        }
        assertTrue("no walkable edges in a city tile", foot > 100)
    }

    @Test
    fun geometryIsNotDegenerate() {
        val tile = tile()
        for (line in tile.lines) {
            assertTrue("a drawn line needs at least two points", line.points.size >= 4)
            assertTrue("point array must be even", line.points.size % 2 == 0)
        }
        for (poly in tile.polys) {
            assertTrue("a polygon needs at least three points", poly.points.size >= 6)
        }
    }

    @Test
    fun namesResolve() {
        val tile = tile()
        val named = tile.names.filter { it.isNotBlank() }
        assertTrue("a real city tile has street names", named.isNotEmpty())
        assertTrue(tile.lines.any { tile.name(it.nameIndex) != null })
    }
}
