package com.pointtracker.egypt.data.map

import java.io.File
import kotlin.math.abs

/**
 * The set of installed region packages the app can draw and route from. A package that is listed in
 * the database but whose file is missing is not opened here, so the app never claims coverage it
 * does not physically have.
 */
class MapDataStore(private val mapsDir: File) {

    private val cache = TileCache(64)

    /** How many tiles the last viewport read produced. Used by the device performance test. */
    @Volatile
    var lastTileCount: Int = 0
        private set
    @Volatile
    private var packages: List<RegionPackage> = emptyList()
    @Volatile
    private var loadedSignature: String = ""

    fun reload(installedFiles: List<File>) {
        val signature = installedFiles.map { it.name + ":" + it.length() }.sorted().joinToString("|")
        if (signature == loadedSignature) return
        synchronized(this) {
            if (signature == loadedSignature) return
            packages.forEach { it.close() }
            packages = installedFiles.filter { it.exists() && it.length() > 0 }.mapNotNull { file ->
                try {
                    RegionPackage(file)
                } catch (_: Exception) {
                    null
                }
            }
            loadedSignature = signature
            cache.clear()
        }
    }

    fun installed(): List<RegionPackage> = packages

    fun installedIds(): List<String> = packages.map { it.manifest.id }

    fun isInstalled(id: String): Boolean = packages.any { it.manifest.id == id }

    fun coversPoint(lat: Double, lon: Double): Boolean = packages.any { it.contains(lat, lon) }

    fun packagesCovering(lat: Double, lon: Double): List<RegionPackage> =
        packages.filter { it.contains(lat, lon) }

    fun tilesIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, limit: Int = 400): List<MapTile> {
        val out = ArrayList<MapTile>()
        val result = readTiles(minLat, minLon, maxLat, maxLon, limit, out)
        lastTileCount = result.size
        return result
    }

    private fun readTiles(
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double,
        limit: Int,
        out: ArrayList<MapTile>
    ): List<MapTile> {
        for (pkg in packages) {
            for (ref in pkg.tileRefsIn(minLat, minLon, maxLat, maxLon)) {
                if (out.size >= limit) return out
                val cached = cache.get(pkg.manifest.id, ref.x, ref.y)
                if (cached != null) {
                    out.add(cached)
                    continue
                }
                val tile = try {
                    pkg.readTile(ref)
                } catch (_: Exception) {
                    null
                }
                if (tile != null) {
                    cache.put(pkg.manifest.id, tile)
                    out.add(tile)
                }
            }
        }
        return out
    }

    fun tileAt(lat: Double, lon: Double): MapTile? {
        val x = TileFormat.tileX(lon)
        val y = TileFormat.tileY(lat)
        for (pkg in packages) {
            if (!pkg.contains(lat, lon)) continue
            val cached = cache.get(pkg.manifest.id, x, y)
            if (cached != null) return cached
            val tile = try {
                pkg.readTile(x, y)
            } catch (_: Exception) {
                null
            }
            if (tile != null) {
                cache.put(pkg.manifest.id, tile)
                return tile
            }
        }
        return null
    }

    /** Nearest street or path name around a coordinate, used to describe a location. */
    fun nearestFeatureName(lat: Double, lon: Double, radiusM: Double = 60.0): String? {
        val dLat = radiusM / 111320.0
        val dLon = radiusM / (111320.0 * abs(Math.cos(Math.toRadians(lat))).coerceAtLeast(0.2))
        var bestName: String? = null
        var bestDist = Double.MAX_VALUE
        for (tile in tilesIn(lat - dLat, lon - dLon, lat + dLat, lon + dLon, limit = 9)) {
            for (line in tile.lines) {
                val name = tile.name(line.nameIndex) ?: continue
                var i = 0
                while (i + 3 < line.points.size) {
                    val d = com.pointtracker.egypt.core.Geo.projectOnSegment(
                        lat, lon, line.points[i], line.points[i + 1], line.points[i + 2], line.points[i + 3]
                    ).distanceMeters
                    if (d < bestDist) {
                        bestDist = d
                        bestName = name
                    }
                    i += 2
                }
            }
        }
        return if (bestDist <= radiusM) bestName else null
    }

    fun close() {
        packages.forEach { it.close() }
        packages = emptyList()
        loadedSignature = ""
        cache.clear()
    }
}
