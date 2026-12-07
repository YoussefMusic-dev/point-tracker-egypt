package com.pointtracker.egypt.data.map

import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class TileRef(
    val x: Int,
    val y: Int,
    val entry: String,
    val nodes: Int = 0,
    val edges: Int = 0,
    val bytes: Int = 0
)

/**
 * A downloaded, installed region package. The package is a zip holding a manifest and one binary
 * tile per 0.05 degree cell. Tiles are read on demand, so a country-sized package never has to fit
 * in memory, and the manifest is only parsed when it is first needed.
 */
class RegionPackage(val file: File) : AutoCloseable {

    private val lock = Any()

    private val fileLength: Long = file.length()
    private val fileModified: Long = file.lastModified()

    val manifest: RegionManifest by lazy {
        val zip = ZipFile(file)
        try {
            val entry: ZipEntry = zip.getEntry("manifest.json")
                ?: throw IllegalStateException("package has no manifest")
            val text = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
            RegionManifest.parse(JSONObject(text))
        } finally {
            zip.close()
        }
    }

    private val cellIndex: HashMap<Long, TileRef> by lazy {
        val map = HashMap<Long, TileRef>(manifest.tiles.size * 2)
        for (tile in manifest.tiles) map[cellKey(tile.x, tile.y)] = tile
        map
    }

    private var zip: ZipFile? = null

    /** Parses the manifest and builds the tile index now, on whatever thread calls this. */
    fun prepare() {
        manifest
        cellIndex
    }

    /** True when this open package still describes the file on disk. */
    fun isSameFile(other: File): Boolean =
        other.length() == fileLength && other.lastModified() == fileModified

    private fun cellKey(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)

    private fun zip(): ZipFile = synchronized(lock) {
        zip ?: ZipFile(file).also { zip = it }
    }

    fun contains(lat: Double, lon: Double): Boolean =
        lat >= manifest.minLat && lat <= manifest.maxLat && lon >= manifest.minLon && lon <= manifest.maxLon

    fun tileRefsIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double): List<TileRef> {
        val m = manifest
        if (maxLat < m.minLat || minLat > m.maxLat || maxLon < m.minLon || minLon > m.maxLon) {
            return emptyList()
        }
        val index = cellIndex
        if (index.isEmpty()) return emptyList()
        val x0 = TileFormat.tileX(maxOf(minLon, m.minLon))
        val x1 = TileFormat.tileX(minOf(maxLon, m.maxLon))
        val y0 = TileFormat.tileY(maxOf(minLat, m.minLat))
        val y1 = TileFormat.tileY(minOf(maxLat, m.maxLat))
        val cells = (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong()
        if (cells > 250_000L) {
            // a country-wide view: walking the index is cheaper than probing millions of empty cells
            return index.values.filter { it.x in x0..x1 && it.y in y0..y1 }
        }
        val out = ArrayList<TileRef>(minOf(index.size, 512))
        for (x in x0..x1) {
            for (y in y0..y1) {
                val ref = index[cellKey(x, y)] ?: continue
                out.add(ref)
            }
        }
        return out
    }

    fun readTile(ref: TileRef): MapTile? {
        val bytes = synchronized(lock) {
            val z = zip()
            val entry = z.getEntry(ref.entry) ?: return null
            z.getInputStream(entry).use { it.readBytes() }
        }
        return TileCodec.decode(bytes)
    }

    fun readTile(x: Int, y: Int): MapTile? {
        val ref = cellIndex[cellKey(x, y)] ?: return null
        return readTile(ref)
    }

    override fun close() {
        synchronized(lock) {
            try {
                zip?.close()
            } catch (_: Exception) {
            }
            zip = null
        }
    }
}

data class RegionManifest(
    val id: String,
    val name: String,
    val kind: String,
    val version: String,
    val created: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val tileDeg: Double,
    val nodeCount: Int,
    val edgeCount: Int,
    val attribution: String,
    val source: String,
    val license: String,
    val tiles: List<TileRef>
) {
    fun coversArea(lat: Double, lon: Double): Boolean =
        lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon

    companion object {
        fun parse(json: JSONObject): RegionManifest {
            val tilesArray = json.optJSONArray("tiles")
            val tiles = ArrayList<TileRef>()
            if (tilesArray != null) {
                for (i in 0 until tilesArray.length()) {
                    val t = tilesArray.getJSONObject(i)
                    tiles.add(
                        TileRef(
                            x = t.getInt("x"),
                            y = t.getInt("y"),
                            entry = t.getString("entry"),
                            nodes = t.optInt("nodes"),
                            edges = t.optInt("edges"),
                            bytes = t.optInt("bytes")
                        )
                    )
                }
            }
            return RegionManifest(
                id = json.getString("id"),
                name = json.optString("name", json.getString("id")),
                kind = json.optString("kind", "region"),
                version = json.optString("version", "1"),
                created = json.optString("created", ""),
                minLat = json.getDouble("minLat"),
                minLon = json.getDouble("minLon"),
                maxLat = json.getDouble("maxLat"),
                maxLon = json.getDouble("maxLon"),
                tileDeg = json.optDouble("tileDeg", TileFormat.TILE_DEG),
                nodeCount = json.optInt("nodeCount"),
                edgeCount = json.optInt("edgeCount"),
                attribution = json.optString("attribution", "© OpenStreetMap contributors"),
                source = json.optString("source", "OpenStreetMap"),
                license = json.optString("license", "ODbL 1.0"),
                tiles = tiles
            )
        }
    }
}

/** Small LRU cache of decoded tiles so panning does not re-decode the same cells. */
class TileCache(private val maxTiles: Int = 48) {
    private val map = object : LinkedHashMap<String, MapTile>(maxTiles, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MapTile>?): Boolean =
            size > maxTiles
    }

    fun get(packageId: String, x: Int, y: Int): MapTile? = synchronized(map) {
        map["$packageId/$x/$y"]
    }

    fun put(packageId: String, tile: MapTile): MapTile = synchronized(map) {
        map["$packageId/${tile.x}/${tile.y}"] = tile
        tile
    }

    fun clear() = synchronized(map) { map.clear() }
}
