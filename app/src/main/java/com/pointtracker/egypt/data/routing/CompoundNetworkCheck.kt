package com.pointtracker.egypt.data.routing

import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapTile
import com.pointtracker.egypt.data.map.TileFormat

/**
 * What can honestly be said about one compound path and the street network around it, worked out
 * from the installed map tiles alone.
 *
 * It answers the two questions the compound screen has to answer without inventing anything: does
 * this connection actually reach a walkable street, and when it does not, how far away is the
 * nearest one. It uses the same reach the router uses, so the sentence on the screen and the route
 * on the map cannot disagree.
 */
data class CompoundPathStatus(
    val pathId: String,
    val isConnector: Boolean,
    val joined: Boolean,
    /** How far the joined end sits from the walkable street it reaches. */
    val gapM: Double? = null,
    /** How far the nearest walkable street is, when the connection does not reach one. */
    val nearestStreetM: Double? = null,
    val streetName: String? = null,
    /** True when no installed package covers this path at all. */
    val noMapData: Boolean = false
)

object CompoundNetworkCheck {

    /** The same reach the router uses for a compound connection. */
    const val SNAP_M: Double = PedestrianRouter.CONNECTOR_SNAP_M

    fun statuses(tiles: List<MapTile>, paths: List<UserCreatedPath>): Map<String, CompoundPathStatus> =
        paths.filter { it.isStreetConnector }.associate { it.id to status(tiles, it) }

    fun status(tiles: List<MapTile>, path: UserCreatedPath): CompoundPathStatus {
        val from = nearestStreet(tiles, path.fromLat, path.fromLon)
        val to = nearestStreet(tiles, path.toLat, path.toLon)
        val best = listOfNotNull(from, to).minByOrNull { it.distanceM }
            ?: return CompoundPathStatus(
                pathId = path.id,
                isConnector = path.isStreetConnector,
                joined = false,
                noMapData = true
            )
        return if (best.distanceM <= SNAP_M) {
            CompoundPathStatus(
                pathId = path.id,
                isConnector = path.isStreetConnector,
                joined = true,
                gapM = best.distanceM,
                streetName = best.name
            )
        } else {
            CompoundPathStatus(
                pathId = path.id,
                isConnector = path.isStreetConnector,
                joined = false,
                nearestStreetM = best.distanceM,
                streetName = best.name
            )
        }
    }

    private data class StreetHit(val distanceM: Double, val name: String?)

    private fun nearestStreet(tiles: List<MapTile>, lat: Double, lon: Double): StreetHit? {
        var best = Double.MAX_VALUE
        var bestName: String? = null
        for (tile in tiles) {
            for (edge in tile.edges) {
                if (edge.flags and TileFormat.FLAG_FOOT == 0) continue
                val from = tile.nodes.getOrNull(edge.from) ?: continue
                val to = tile.nodes.getOrNull(edge.to) ?: continue
                val projection = Geo.projectOnSegment(lat, lon, from.lat, from.lon, to.lat, to.lon)
                if (projection.distanceMeters < best) {
                    best = projection.distanceMeters
                    bestName = tile.name(edge.nameIndex)
                }
            }
        }
        return if (best == Double.MAX_VALUE) null else StreetHit(best, bestName)
    }
}
