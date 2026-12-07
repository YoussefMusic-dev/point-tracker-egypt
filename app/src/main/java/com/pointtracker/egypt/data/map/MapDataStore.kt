package com.pointtracker.egypt.data.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** A tile reference together with the package that holds it. */
data class PackageTileRef(val packageId: String, val ref: TileRef)

/**
 * The set of installed region packages the app can draw and route from. A package that is listed in
 * the database but whose file is missing is not opened here, so the app never claims coverage it
 * does not physically have.
 *
 * Opening a package reads and parses its manifest, which for a country-sized package is close to a
 * megabyte of JSON, so [reload] runs off the main thread and packages that are already open are
 * reused instead of parsed again every time another one is added.
 */
class MapDataStore(private val mapsDir: File) {

    private val cache = TileCache(96)

    @Volatile
    private var packages: List<RegionPackage> = emptyList()

    @Volatile
    private var loadedSignature: String = ""

    /** How many tiles the last viewport read produced. Used by the device performance test. */
    @Volatile
    var lastTileCount: Int = 0
        private set

    /** Called by the map view once it has tiles on screen. Used by the device performance test. */
    fun noteRenderedTiles(count: Int) {
        lastTileCount = count
    }

    /** Changes whenever the installed set changes, so the map view knows to read its tiles again. */
    @Volatile
    var dataVersion: Int = 0
        private set

    suspend fun reload(installedFiles: List<File>) = withContext(Dispatchers.IO) { reloadBlocking(installedFiles) }

    fun reloadBlocking(installedFiles: List<File>) {
        val wanted = installedFiles.filter { it.exists() && it.length() > 0 }
        val signature = wanted
            .map { it.name + ":" + it.length() + ":" + it.lastModified() }
            .sorted()
            .joinToString("|")
        if (signature == loadedSignature) return
        synchronized(this) {
            if (signature == loadedSignature) return
            val open = packages.associateBy { it.file.absolutePath }
            val next = wanted.mapNotNull { file ->
                val existing = open[file.absolutePath]
                if (existing != null && existing.isSameFile(file)) {
                    existing
                } else {
                    try {
                        RegionPackage(file).also { it.prepare() }
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val keep = next.map { it.file.absolutePath }.toSet()
            packages.forEach { if (it.file.absolutePath !in keep) it.close() }
            packages = next
            loadedSignature = signature
            cache.clear()
            dataVersion++
        }
    }

    fun installed(): List<RegionPackage> = packages

    fun installedIds(): List<String> = packages.map { it.manifest.id }

    fun isInstalled(id: String): Boolean = packages.any { it.manifest.id == id }

    fun coversPoint(lat: Double, lon: Double): Boolean = packages.any { it.contains(lat, lon) }

    fun packagesCovering(lat: Double, lon: Double): List<RegionPackage> =
        packages.filter { it.contains(lat, lon) }

    /**
     * Which package owns the ground when more than one covers it. The finer detail wins, and
     * between two packages of the same detail the smaller, more specific region wins over the
     * larger one, so a city is never covered by the country package that also contains it.
     * A package that does not cover the area is not drawn at all.
     */
    private fun rankedPackages(): List<RegionPackage> = packages.sortedWith(
        compareBy<RegionPackage> { it.manifest.tileDeg }
            .thenBy { (it.manifest.maxLat - it.manifest.minLat) * (it.manifest.maxLon - it.manifest.minLon) }
            .thenBy { it.manifest.id }
    )

    private fun tileKey(x: Int, y: Int): Long = (x.toLong() shl 32) xor (y.toLong() and 0xFFFFFFFFL)

    /** Tile references for the visible area, without reading any tile yet. */
    fun refsIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, limit: Int = 160): List<PackageTileRef> {
        val out = ArrayList<PackageTileRef>()
        val seen = HashSet<Long>()
        for (pkg in rankedPackages()) {
            for (ref in pkg.tileRefsIn(minLat, minLon, maxLat, maxLon)) {
                if (!seen.add(tileKey(ref.x, ref.y))) continue
                if (out.size >= limit) return out
                out.add(PackageTileRef(pkg.manifest.id, ref))
            }
        }
        return out
    }

    /** Reads one tile from the package that owns it. Call off the main thread. */
    fun readTile(packageId: String, ref: TileRef): MapTile? {
        val cached = cache.get(packageId, ref.x, ref.y)
        if (cached != null) return cached
        val pkg = packages.firstOrNull { it.manifest.id == packageId } ?: return null
        val tile = try {
            pkg.readTile(ref)
        } catch (_: Exception) {
            null
        }
        if (tile != null) cache.put(packageId, tile)
        return tile
    }

    fun tilesIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, limit: Int = 400): List<MapTile> {
        val out = ArrayList<MapTile>()
        val seen = HashSet<Long>()
        for (pkg in rankedPackages()) {
            for (ref in pkg.tileRefsIn(minLat, minLon, maxLat, maxLon)) {
                if (!seen.add(tileKey(ref.x, ref.y))) continue
                if (out.size >= limit) break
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
        lastTileCount = out.size
        return out
    }

    fun tileAt(lat: Double, lon: Double): MapTile? {
        val x = TileFormat.tileX(lon)
        val y = TileFormat.tileY(lat)
        for (pkg in rankedPackages()) {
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
