package com.pointtracker.egypt.data.map

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Binary tile format shared with the data pipeline (tools/build_packages.py).
 *
 * Layout, little endian:
 *   int32 magic 'PTT1', int32 version, int32 tileX, int32 tileY,
 *   int32 nodeCount, int32 edgeCount, int32 lineCount, int32 polyCount, int32 poiCount, int32 nameCount,
 *   names:  nameCount x (uint16 byteLength, UTF-8 bytes)
 *   nodes:  nodeCount x (int64 osmId, int32 latE7, int32 lonE7)
 *   edges:  edgeCount x (int32 fromNode, int32 toNode, uint16 lengthDecimetres, uint8 flags, uint16 nameIndex)
 *   lines:  lineCount x (uint8 class, uint16 nameIndex, uint16 pointCount, pointCount x (int32 latE7, int32 lonE7))
 *   polys:  polyCount x (uint8 class, uint16 nameIndex, uint16 pointCount, pointCount x (int32 latE7, int32 lonE7))
 *   pois:   poiCount  x (uint8 kind, uint16 nameIndex, int32 latE7, int32 lonE7)
 *
 * Coordinates are stored as integers scaled by 1e7 (about 1.1 cm) so a tile round-trips its geometry
 * exactly. Saved user locations never go through this format: they live in Room as unrounded doubles.
 */
object TileFormat {
    const val MAGIC = 0x50545431 // 'PTT1'
    const val VERSION = 1
    const val TILE_DEG = 0.05
    const val NO_NAME = 0xFFFF

    // edge flags
    const val FLAG_FOOT = 1
    const val FLAG_STAIRS = 2
    const val FLAG_ONEWAY = 4
    const val FLAG_ACCESSIBLE = 8
    const val FLAG_RESTRICTED = 16

    // line classes
    const val LINE_MOTORWAY = 1
    const val LINE_TRUNK = 2
    const val LINE_PRIMARY = 3
    const val LINE_SECONDARY = 4
    const val LINE_TERTIARY = 5
    const val LINE_RESIDENTIAL = 6
    const val LINE_SERVICE = 7
    const val LINE_FOOTWAY = 8
    const val LINE_PEDESTRIAN = 9
    const val LINE_TRACK = 10
    const val LINE_CYCLEWAY = 11
    const val LINE_OTHER = 12

    // polygon classes
    const val POLY_BUILDING = 1
    const val POLY_WATER = 2
    const val POLY_GREEN = 3
    const val POLY_LANDUSE = 4
    const val POLY_PARKING = 5
    const val POLY_OTHER = 6

    // poi kinds
    const val POI_SHOP = 1
    const val POI_FOOD = 2
    const val POI_SCHOOL = 3
    const val POI_HEALTH = 4
    const val POI_WORSHIP = 5
    const val POI_TRANSPORT = 6
    const val POI_ENTRANCE = 7
    const val POI_PARKING = 8
    const val POI_OTHER = 9

    fun tileX(lon: Double): Int = Math.floor(lon / TILE_DEG).toInt()
    fun tileY(lat: Double): Int = Math.floor(lat / TILE_DEG).toInt()
    fun tileName(x: Int, y: Int): String = "tiles/${x}_$y.bin"
}

data class TileNode(val osmId: Long, val lat: Double, val lon: Double)

data class TileEdge(
    val from: Int,
    val to: Int,
    val lengthM: Double,
    val flags: Int,
    val nameIndex: Int
) {
    val footAllowed: Boolean get() = flags and TileFormat.FLAG_FOOT != 0
    val stairs: Boolean get() = flags and TileFormat.FLAG_STAIRS != 0
    val oneway: Boolean get() = flags and TileFormat.FLAG_ONEWAY != 0
    val accessible: Boolean get() = flags and TileFormat.FLAG_ACCESSIBLE != 0
    val restricted: Boolean get() = flags and TileFormat.FLAG_RESTRICTED != 0
}

/** Points are stored flat: lat0, lon0, lat1, lon1, ... */
data class TileLine(val cls: Int, val nameIndex: Int, val points: DoubleArray)
data class TilePoly(val cls: Int, val nameIndex: Int, val points: DoubleArray)
data class TilePoi(val kind: Int, val nameIndex: Int, val lat: Double, val lon: Double)

data class MapTile(
    val x: Int,
    val y: Int,
    val names: List<String>,
    val nodes: List<TileNode>,
    val edges: List<TileEdge>,
    val lines: List<TileLine>,
    val polys: List<TilePoly>,
    val pois: List<TilePoi>
) {
    fun name(index: Int): String? =
        if (index < 0 || index >= names.size) null else names[index].ifBlank { null }

    val minLat: Double get() = y * TileFormat.TILE_DEG
    val minLon: Double get() = x * TileFormat.TILE_DEG
    val maxLat: Double get() = minLat + TileFormat.TILE_DEG
    val maxLon: Double get() = minLon + TileFormat.TILE_DEG
}

object TileCodec {
    fun decode(bytes: ByteArray): MapTile {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        require(magic == TileFormat.MAGIC) { "not a tile file (bad magic)" }
        val version = buf.int
        require(version == TileFormat.VERSION) { "unsupported tile version $version" }
        val tileX = buf.int
        val tileY = buf.int
        val nodeCount = buf.int
        val edgeCount = buf.int
        val lineCount = buf.int
        val polyCount = buf.int
        val poiCount = buf.int
        val nameCount = buf.int

        val names = ArrayList<String>(nameCount)
        for (i in 0 until nameCount) {
            val len = buf.short.toInt() and 0xFFFF
            val raw = ByteArray(len)
            buf.get(raw)
            names.add(String(raw, Charsets.UTF_8))
        }

        val nodes = ArrayList<TileNode>(nodeCount)
        for (i in 0 until nodeCount) {
            val osmId = buf.long
            val lat = buf.int / 1e7
            val lon = buf.int / 1e7
            nodes.add(TileNode(osmId, lat, lon))
        }

        val edges = ArrayList<TileEdge>(edgeCount)
        for (i in 0 until edgeCount) {
            val from = buf.int
            val to = buf.int
            val lenDm = buf.short.toInt() and 0xFFFF
            val flags = buf.get().toInt() and 0xFF
            val nameIdx = buf.short.toInt() and 0xFFFF
            edges.add(TileEdge(from, to, lenDm / 10.0, flags, nameIdx))
        }

        val lines = ArrayList<TileLine>(lineCount)
        for (i in 0 until lineCount) {
            val cls = buf.get().toInt() and 0xFF
            val nameIdx = buf.short.toInt() and 0xFFFF
            val ptCount = buf.short.toInt() and 0xFFFF
            val pts = DoubleArray(ptCount * 2)
            for (p in 0 until ptCount) {
                pts[p * 2] = buf.int / 1e7
                pts[p * 2 + 1] = buf.int / 1e7
            }
            lines.add(TileLine(cls, nameIdx, pts))
        }

        val polys = ArrayList<TilePoly>(polyCount)
        for (i in 0 until polyCount) {
            val cls = buf.get().toInt() and 0xFF
            val nameIdx = buf.short.toInt() and 0xFFFF
            val ptCount = buf.short.toInt() and 0xFFFF
            val pts = DoubleArray(ptCount * 2)
            for (p in 0 until ptCount) {
                pts[p * 2] = buf.int / 1e7
                pts[p * 2 + 1] = buf.int / 1e7
            }
            polys.add(TilePoly(cls, nameIdx, pts))
        }

        val pois = ArrayList<TilePoi>(poiCount)
        for (i in 0 until poiCount) {
            val kind = buf.get().toInt() and 0xFF
            val nameIdx = buf.short.toInt() and 0xFFFF
            val lat = buf.int / 1e7
            val lon = buf.int / 1e7
            pois.add(TilePoi(kind, nameIdx, lat, lon))
        }

        return MapTile(tileX, tileY, names, nodes, edges, lines, polys, pois)
    }
}
