package com.pointtracker.egypt.data.routing

import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.data.map.MapTile
import com.pointtracker.egypt.data.map.TileFormat
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor

data class RoutePoint(val lat: Double, val lon: Double)

data class RouteStep(
    val name: String?,
    val distanceM: Double,
    val stairs: Boolean,
    val userPath: Boolean
)

data class RouteResult(
    val points: List<RoutePoint>,
    val distanceM: Double,
    val durationS: Double,
    val steps: List<RouteStep>,
    val snappedStart: RoutePoint? = null,
    val snappedEnd: RoutePoint? = null,
    val startSnapDistanceM: Double = 0.0,
    val endSnapDistanceM: Double = 0.0,
    val userPathEdges: Int = 0,
    val error: RouteError? = null,
    val errorDetail: String? = null,
    /** How far from a walkable path a point may be before the route refuses; the screen states it. */
    val snapLimitM: Double = 0.0
) {
    val ok: Boolean get() = error == null && points.size >= 2
}

enum class RouteError {
    NO_MAP_DATA,
    START_NOT_ON_NETWORK,
    END_NOT_ON_NETWORK,
    COMPOUND_NETWORK_NOT_CONNECTED,
    DISCONNECTED,
    SAME_POINT
}

/**
 * Pedestrian routing over the installed OpenStreetMap packages plus the user's own compound network.
 *
 * Deliberate limits, matching the specification:
 *  - only walkable ways enter the graph; roads where pedestrians are forbidden are penalised and
 *    motorways never enter it,
 *  - the user's own paths are added as extra edges, and a compound reaches the street network only
 *    through a connector path the user drew, never through an automatically invented link,
 *  - when the graph is disconnected the router says so and explains which side is missing.
 */
class PedestrianRouter(private val mapData: MapDataStore) {

    companion object {
        /**
         * How close the street end of a compound connection has to come to a walkable street before
         * the app treats the two as joined. Further away the connection is kept and shown, but the
         * app says it does not reach the street instead of inventing a link to it.
         */
        const val CONNECTOR_SNAP_M = 12.0
    }

    // prepare() and route() share the node and edge arrays, and the view model can start a second
    // route before the first has finished, so they are serialised on one lock.
    private val lock = Any()

    private val nodeLat = ArrayList<Double>()
    private val nodeLon = ArrayList<Double>()
    private val nodeOsmId = ArrayList<Long>()
    private val nodeKey = HashMap<Long, Int>()
    private val nodeGrid = HashMap<Long, MutableList<Int>>()

    private var adjOffsets = IntArray(0)
    private var adjEdges = IntArray(0)

    private val edgeA = ArrayList<Int>()
    private val edgeB = ArrayList<Int>()
    private val edgeLen = ArrayList<Double>()
    private val edgeFlags = ArrayList<Int>()
    private val edgeName = ArrayList<String?>()
    private val edgeIsUserPath = ArrayList<Boolean>()

    private var built = false
    private var prepared = false
    private var userPathEdgeCount = 0

    private val gridDeg = 0.004

    private fun cellKey(lat: Double, lon: Double): Long {
        val cy = floor(lat / gridDeg).toLong()
        val cx = floor(lon / gridDeg).toLong()
        return (cy shl 32) xor (cx and 0xFFFFFFFFL)
    }

    private fun addNode(key: Long, lat: Double, lon: Double): Int {
        val existing = nodeKey[key]
        if (existing != null) return existing
        val index = nodeLat.size
        nodeKey[key] = index
        nodeLat.add(lat)
        nodeLon.add(lon)
        nodeOsmId.add(key)
        nodeGrid.getOrPut(cellKey(lat, lon)) { ArrayList() }.add(index)
        return index
    }

    private fun addEdge(a: Int, b: Int, lengthM: Double, flags: Int, name: String?, userPath: Boolean) {
        edgeA.add(a)
        edgeB.add(b)
        edgeLen.add(lengthM)
        edgeFlags.add(flags)
        edgeName.add(name)
        edgeIsUserPath.add(userPath)
        if (userPath) userPathEdgeCount++
        built = false
    }

    private fun rebuildAdjacency() {
        val n = nodeLat.size
        val degree = IntArray(n)
        for (i in edgeA.indices) {
            degree[edgeA[i]]++
            degree[edgeB[i]]++
        }
        adjOffsets = IntArray(n + 1)
        var total = 0
        for (i in 0 until n) {
            adjOffsets[i] = total
            total += degree[i]
        }
        adjOffsets[n] = total
        adjEdges = IntArray(total)
        val cursor = adjOffsets.copyOf()
        for (i in edgeA.indices) {
            val a = edgeA[i]
            val b = edgeB[i]
            adjEdges[cursor[a]] = i
            cursor[a] = cursor[a] + 1
            adjEdges[cursor[b]] = i
            cursor[b] = cursor[b] + 1
        }
        built = true
    }

    /** How many walkable nodes and edges are currently loaded, for the on-device checks. */
    fun loadedNodeCount(): Int = nodeLat.size

    fun loadedEdgeCount(): Int = edgeA.size

    private fun ensureBuilt() {
        if (!built) rebuildAdjacency()
    }

    private fun edgeCost(edgeIndex: Int): Double {
        val flags = edgeFlags[edgeIndex]
        var cost = edgeLen[edgeIndex]
        if (flags and TileFormat.FLAG_STAIRS != 0) cost *= 1.6
        if (flags and TileFormat.FLAG_RESTRICTED != 0) cost *= 3.0
        if (flags and TileFormat.FLAG_FOOT == 0) cost *= 4.0
        return cost
    }

    private fun other(edgeIndex: Int, node: Int): Int =
        if (edgeA[edgeIndex] == node) edgeB[edgeIndex] else edgeA[edgeIndex]

    fun clear() = synchronized(lock) {
        nodeLat.clear(); nodeLon.clear(); nodeOsmId.clear(); nodeKey.clear(); nodeGrid.clear()
        edgeA.clear(); edgeB.clear(); edgeLen.clear(); edgeFlags.clear()
        edgeName.clear(); edgeIsUserPath.clear()
        adjOffsets = IntArray(0); adjEdges = IntArray(0)
        built = false; prepared = false; userPathEdgeCount = 0
    }

    /**
     * Loads every tile covering the box between start and end (plus margin) and adds the user's
     * compound paths. Returns false when no installed package covers the area at all.
     */
    fun prepare(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double,
        userPaths: List<UserCreatedPath> = emptyList(),
        savedLocations: Map<String, SavedLocation> = emptyMap(),
        marginM: Double = 300.0
    ): Boolean {
        val marginLat = marginM / 111320.0
        val midLat = (startLat + endLat) / 2.0
        val marginLon = marginM / (111320.0 * abs(cos(Math.toRadians(midLat))).coerceAtLeast(0.2))
        val minLat = minOf(startLat, endLat) - marginLat
        val maxLat = maxOf(startLat, endLat) + marginLat
        val minLon = minOf(startLon, endLon) - marginLon
        val maxLon = maxOf(startLon, endLon) + marginLon
        val tiles: List<MapTile> = mapData.tilesIn(minLat, minLon, maxLat, maxLon, limit = 2500)
        return prepareWithTiles(tiles, userPaths, savedLocations)
    }

    /**
     * The same preparation, from tiles that are already in hand. This is what the on-device and JVM
     * checks drive, and it is the same code path a real route takes.
     *
     * A compound the user has drawn is a pedestrian network in its own right: when no installed
     * package covers the area, the compound's own paths are still loaded and routed over, and the
     * route only refuses when there is neither a package nor a path.
     */
    fun prepareWithTiles(
        tiles: List<MapTile>,
        userPaths: List<UserCreatedPath> = emptyList(),
        savedLocations: Map<String, SavedLocation> = emptyMap()
    ): Boolean = synchronized(lock) {
        clear()
        for (tile in tiles) {
            val localToGlobal = IntArray(tile.nodes.size)
            for (i in tile.nodes.indices) {
                val node = tile.nodes[i]
                localToGlobal[i] = addNode(node.osmId, node.lat, node.lon)
            }
            for (edge in tile.edges) {
                if (edge.from !in localToGlobal.indices || edge.to !in localToGlobal.indices) continue
                val a = localToGlobal[edge.from]
                val b = localToGlobal[edge.to]
                addEdge(a, b, edge.lengthM, edge.flags, tile.name(edge.nameIndex), false)
            }
        }

        rebuildAdjacency()
        addUserPaths(userPaths, savedLocations)
        rebuildAdjacency()
        prepared = tiles.isNotEmpty() || userPaths.isNotEmpty()
        return prepared
    }

    private fun syntheticKey(locationId: String?, lat: Double, lon: Double): Long {
        if (locationId != null) return "loc:$locationId".hashCode().toLong()
        val latE7 = Math.round(lat * 1e7)
        val lonE7 = Math.round(lon * 1e7)
        return (latE7 * 31_000_019L) xor lonE7
    }

    private fun addUserPaths(paths: List<UserCreatedPath>, saved: Map<String, SavedLocation>) {
        for (path in paths) {
            val aKey = syntheticKey(path.fromLocationId, path.fromLat, path.fromLon)
            val bKey = syntheticKey(path.toLocationId, path.toLat, path.toLon)
            val a = nodeKey[aKey] ?: addNode(aKey, path.fromLat, path.fromLon)
            val b = nodeKey[bKey] ?: addNode(bKey, path.toLat, path.toLon)
            val length = path.manualLengthM
                ?: Geo.distanceMeters(path.fromLat, path.fromLon, path.toLat, path.toLon)
            var flags = TileFormat.FLAG_FOOT
            if (path.stairs) flags = flags or TileFormat.FLAG_STAIRS
            if (path.accessible && !path.stairs) flags = flags or TileFormat.FLAG_ACCESSIBLE
            if (path.restricted) flags = flags or TileFormat.FLAG_RESTRICTED
            val label = path.name.ifBlank { null }
            addEdge(a, b, length, flags, label, true)
            if (path.bidirectional) addEdge(b, a, length, flags, label, true)
            if (path.isStreetConnector) {
                // A connection the user drew is allowed to join the street network, but only at the
                // end that actually reaches a street, and only within a short, stated radius. The
                // compound end keeps its own identity, so the compound stays joined where it was
                // drawn instead of being moved onto the nearest street node.
                attachToStreet(a, path.fromLat, path.fromLon, label)
                attachToStreet(b, path.toLat, path.toLon, label)
            }
        }
    }

    /**
     * Joins one end of a compound connection to the walkable street it reaches: a short edge of the
     * real ground distance, from the compound point to the nearest point on a walkable street. An
     * end that is further than [CONNECTOR_SNAP_M] from any street is left unjoined, and the screen
     * says so rather than pretending the compound is connected.
     */
    private fun attachToStreet(node: Int, lat: Double, lon: Double, label: String?) {
        if (nodeOsmId[node] >= 0) return
        val hit = snap(lat, lon, CONNECTOR_SNAP_M, streetOnly = true) ?: return
        if (hit.node == node) return
        val gap = hit.distanceM.coerceAtLeast(0.5)
        addEdge(node, hit.node, gap, TileFormat.FLAG_FOOT, label, true)
        addEdge(hit.node, node, gap, TileFormat.FLAG_FOOT, label, true)
    }

    private fun nearestWalkableNode(lat: Double, lon: Double, maxDistM: Double): Int? {
        ensureBuilt()
        var best = -1
        var bestDist = maxDistM
        val cy = floor(lat / gridDeg).toLong()
        val cx = floor(lon / gridDeg).toLong()
        for (dy in -1..1) for (dx in -1..1) {
            val list = nodeGrid[(cy + dy shl 32) xor ((cx + dx) and 0xFFFFFFFFL)] ?: continue
            for (idx in list) {
                if (nodeOsmId[idx] < 0) continue
                val d = Geo.distanceMeters(lat, lon, nodeLat[idx], nodeLon[idx])
                if (d < bestDist) {
                    bestDist = d
                    best = idx
                }
            }
        }
        return if (best >= 0) best else null
    }

    private data class SnapResult(val node: Int, val distanceM: Double)

    /**
     * Finds the closest walkable point, snapping either to a node or onto an edge, splitting the edge.
     * With [streetOnly] the compound's own paths are ignored, so a connection is measured against the
     * street network and not against the path it belongs to.
     */
    private fun snap(lat: Double, lon: Double, maxDistM: Double, streetOnly: Boolean = false): SnapResult? {
        ensureBuilt()
        var bestNode = -1
        var bestNodeDist = maxDistM
        var bestEdge = -1
        var bestEdgeDist = maxDistM
        var bestT = 0.0
        var bestLat = lat
        var bestLon = lon
        val cy = floor(lat / gridDeg).toLong()
        val cx = floor(lon / gridDeg).toLong()
        val edgeCandidates = HashSet<Int>()
        for (dy in -2..2) for (dx in -2..2) {
            val list = nodeGrid[(cy + dy shl 32) xor ((cx + dx) and 0xFFFFFFFFL)] ?: continue
            for (idx in list) {
                if (streetOnly && nodeOsmId[idx] < 0) continue
                val d = Geo.distanceMeters(lat, lon, nodeLat[idx], nodeLon[idx])
                if (d < bestNodeDist) {
                    bestNodeDist = d
                    bestNode = idx
                }
                if (d < maxDistM * 3) {
                    var k = adjOffsets[idx]
                    val end = adjOffsets[idx + 1]
                    while (k < end) {
                        edgeCandidates.add(adjEdges[k])
                        k++
                    }
                }
            }
        }
        for (e in edgeCandidates) {
            if (streetOnly) {
                if (edgeIsUserPath[e]) continue
            } else if (edgeFlags[e] and TileFormat.FLAG_FOOT == 0 && !edgeIsUserPath[e]) continue
            val a = edgeA[e]
            val b = edgeB[e]
            val proj = Geo.projectOnSegment(lat, lon, nodeLat[a], nodeLon[a], nodeLat[b], nodeLon[b])
            if (proj.distanceMeters < bestEdgeDist) {
                bestEdgeDist = proj.distanceMeters
                bestEdge = e
                bestT = proj.t
                bestLat = proj.lat
                bestLon = proj.lon
            }
        }
        if (bestNode >= 0 && bestNodeDist <= bestEdgeDist) {
            return SnapResult(bestNode, bestNodeDist)
        }
        if (bestEdge >= 0) {
            val a = edgeA[bestEdge]
            val b = edgeB[bestEdge]
            val flags = edgeFlags[bestEdge]
            val name = edgeName[bestEdge]
            val user = edgeIsUserPath[bestEdge]
            val length = edgeLen[bestEdge]
            val virtualKey = -1_000_000L - nodeLat.size
            val virtualNode = addNode(virtualKey, bestLat, bestLon)
            addEdge(a, virtualNode, length * bestT, flags, name, user)
            addEdge(virtualNode, b, length * (1.0 - bestT), flags, name, user)
            if (flags and TileFormat.FLAG_ONEWAY == 0) {
                addEdge(b, virtualNode, length * (1.0 - bestT), flags, name, user)
                addEdge(virtualNode, a, length * bestT, flags, name, user)
            }
            rebuildAdjacency()
            return SnapResult(virtualNode, bestEdgeDist)
        }
        return null
    }

    private class QueueEntry(val node: Int, val priority: Double) : Comparable<QueueEntry> {
        override fun compareTo(other: QueueEntry): Int = priority.compareTo(other.priority)
    }

    fun route(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double,
        walkingSpeedMps: Double = 1.35,
        accessibilityOnly: Boolean = false,
        maxSnapDistanceM: Double = 150.0
    ): RouteResult = synchronized(lock) {
        val straight = Geo.distanceMeters(startLat, startLon, endLat, endLon)
        if (straight < 0.2) {
            return RouteResult(emptyList(), 0.0, 0.0, emptyList(), error = RouteError.SAME_POINT,
                errorDetail = "Point A and Point B are the same place")
        }
        if (!prepared || nodeLat.isEmpty()) {
            return RouteResult(emptyList(), 0.0, 0.0, emptyList(), error = RouteError.NO_MAP_DATA,
                errorDetail = "No pedestrian network is loaded for this area")
        }
        val startSnap = snap(startLat, startLon, maxSnapDistanceM)
            ?: return RouteResult(emptyList(), 0.0, 0.0, emptyList(), error = RouteError.START_NOT_ON_NETWORK,
                errorDetail = "Point A is not within ${maxSnapDistanceM.toInt()} m of a walkable path in the installed map data")
        val endSnap = snap(endLat, endLon, maxSnapDistanceM)
            ?: return RouteResult(emptyList(), 0.0, 0.0, emptyList(), error = RouteError.END_NOT_ON_NETWORK,
                errorDetail = "Point B is not within ${maxSnapDistanceM.toInt()} m of a walkable path in the installed map data")

        val startNode = startSnap.node
        val endNode = endSnap.node
        val n = nodeLat.size
        val dist = DoubleArray(n) { Double.MAX_VALUE }
        val prevEdge = IntArray(n) { -1 }
        val visited = BooleanArray(n)
        val pq = PriorityQueue<QueueEntry>()
        dist[startNode] = 0.0
        pq.add(QueueEntry(startNode, Geo.distanceMeters(nodeLat[startNode], nodeLon[startNode], nodeLat[endNode], nodeLon[endNode])))
        var found = false
        var pops = 0
        val maxPops = 4_000_000
        while (pq.isNotEmpty()) {
            val current = pq.poll()
            val u = current.node
            if (visited[u]) continue
            visited[u] = true
            if (u == endNode) {
                found = true
                break
            }
            if (++pops > maxPops) break
            var k = adjOffsets[u]
            val end = adjOffsets[u + 1]
            while (k < end) {
                val e = adjEdges[k]
                k++
                val flags = edgeFlags[e]
                if (accessibilityOnly && flags and TileFormat.FLAG_ACCESSIBLE == 0) continue
                val v = other(e, u)
                if (visited[v]) continue
                val nd = dist[u] + edgeCost(e)
                if (nd < dist[v]) {
                    dist[v] = nd
                    prevEdge[v] = e
                    val h = Geo.distanceMeters(nodeLat[v], nodeLon[v], nodeLat[endNode], nodeLon[endNode])
                    pq.add(QueueEntry(v, nd + h))
                }
            }
        }

        if (!found) {
            val reason = if (userPathEdgeCount > 0) RouteError.COMPOUND_NETWORK_NOT_CONNECTED else RouteError.DISCONNECTED
            val detail = if (reason == RouteError.COMPOUND_NETWORK_NOT_CONNECTED)
                "No walking connection found between these points. Your compound network is not joined to the street network. Draw a connection path from your compound point to the street and try again."
            else
                "The walkable network has no continuous path between these points."
            return RouteResult(emptyList(), 0.0, 0.0, emptyList(), error = reason, errorDetail = detail)
        }

        val nodePath = ArrayList<Int>()
        var cur = endNode
        while (cur != startNode) {
            nodePath.add(cur)
            val e = prevEdge[cur]
            if (e < 0) break
            cur = other(e, cur)
        }
        nodePath.add(startNode)
        nodePath.reverse()

        val points = ArrayList<RoutePoint>(nodePath.size + 2)
        points.add(RoutePoint(startLat, startLon))
        for (idx in nodePath) points.add(RoutePoint(nodeLat[idx], nodeLon[idx]))
        points.add(RoutePoint(endLat, endLon))

        val steps = ArrayList<RouteStep>()
        var currentName: String? = null
        var currentLength = 0.0
        var currentStairs = false
        var currentUser = false
        var userEdges = 0
        for (i in 0 until nodePath.size - 1) {
            val a = nodePath[i]
            val b = nodePath[i + 1]
            var usedEdge = -1
            var k = adjOffsets[a]
            val end = adjOffsets[a + 1]
            while (k < end) {
                val e = adjEdges[k]
                k++
                if (other(e, a) == b) {
                    usedEdge = e
                    break
                }
            }
            if (usedEdge < 0) continue
            val segmentLength = edgeLen[usedEdge]
            val name = edgeName[usedEdge]
            val stairs = edgeFlags[usedEdge] and TileFormat.FLAG_STAIRS != 0
            val user = edgeIsUserPath[usedEdge]
            if (user) userEdges++
            if (name != currentName || stairs != currentStairs || user != currentUser) {
                if (currentLength > 0.5) steps.add(RouteStep(currentName, currentLength, currentStairs, currentUser))
                currentName = name
                currentLength = 0.0
                currentStairs = stairs
                currentUser = user
            }
            currentLength += segmentLength
        }
        if (currentLength > 0.5) steps.add(RouteStep(currentName, currentLength, currentStairs, currentUser))

        var geodesicTotal = 0.0
        for (i in 0 until points.size - 1) {
            geodesicTotal += Geo.distanceMeters(points[i].lat, points[i].lon, points[i + 1].lat, points[i + 1].lon)
        }

        return RouteResult(
            points = points,
            distanceM = geodesicTotal,
            durationS = geodesicTotal / walkingSpeedMps.coerceAtLeast(0.3),
            steps = steps,
            snappedStart = RoutePoint(nodeLat[startNode], nodeLon[startNode]),
            snappedEnd = RoutePoint(nodeLat[endNode], nodeLon[endNode]),
            startSnapDistanceM = startSnap.distanceM,
            endSnapDistanceM = endSnap.distanceM,
            userPathEdges = userEdges,
            snapLimitM = maxSnapDistanceM
        )
    }

    fun straightLine(startLat: Double, startLon: Double, endLat: Double, endLon: Double): Double =
        Geo.distanceMeters(startLat, startLon, endLat, endLon)
}
