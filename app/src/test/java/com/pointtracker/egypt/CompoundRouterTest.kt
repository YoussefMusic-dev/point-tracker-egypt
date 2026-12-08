package com.pointtracker.egypt

import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import com.pointtracker.egypt.data.map.MapDataStore
import com.pointtracker.egypt.data.map.MapTile
import com.pointtracker.egypt.data.map.TileEdge
import com.pointtracker.egypt.data.map.TileFormat
import com.pointtracker.egypt.data.map.TileNode
import com.pointtracker.egypt.data.routing.CompoundNetworkCheck
import com.pointtracker.egypt.data.routing.PedestrianRouter
import com.pointtracker.egypt.data.routing.RouteError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The compound walking network, checked without a phone and without a map package.
 *
 * The street network is a square block 200 m on a side, drawn the same way the pipeline draws one,
 * and the compound points sit inside it. These are the numbers the user asked about: his own ways are
 * private in OpenStreetMap, so without his network the route goes around the block, and with it the
 * route is the straight line he drew.
 */
class CompoundRouterTest {

    private val lat0 = 30.0000
    private val lon0 = 31.0000
    private val mPerLat = 111320.0
    private val mPerLon = 111320.0 * Math.cos(Math.toRadians(lat0))

    private fun lat(m: Double) = lat0 + m / mPerLat
    private fun lon(m: Double) = lon0 + m / mPerLon

    /**
     * A long, narrow block of walkable streets: 300 m east to west, 100 m north to south, with a node
     * every 50 m so snapping has somewhere to land. Two points 40 m apart inside it are a 40 m walk
     * with the compound's own path, and a 400 m walk round the block without it.
     */
    private fun blockTile(): MapTile {
        val nodes = ArrayList<TileNode>()
        val index = HashMap<String, Int>()
        fun node(x: Double, y: Double): Int {
            val key = "$x,$y"
            index[key]?.let { return it }
            val i = nodes.size
            nodes.add(TileNode((i + 1).toLong(), lat(y), lon(x)))
            index[key] = i
            return i
        }
        val edges = ArrayList<TileEdge>()
        fun walk(a: Int, b: Int) {
            val from = nodes[a]
            val to = nodes[b]
            val length = Geo.distanceMeters(from.lat, from.lon, to.lat, to.lon)
            edges.add(TileEdge(a, b, length, TileFormat.FLAG_FOOT, 0))
        }
        val step = 50.0
        val width = 300.0
        val height = 100.0
        var d = 0.0
        while (d < width) {
            walk(node(d, 0.0), node(d + step, 0.0))
            walk(node(d, height), node(d + step, height))
            d += step
        }
        d = 0.0
        while (d < height) {
            walk(node(0.0, d), node(0.0, d + step))
            walk(node(width, d), node(width, d + step))
            d += step
        }
        return MapTile(
            x = Math.floor(lon0 / TileFormat.TILE_DEG).toInt(),
            y = Math.floor(lat0 / TileFormat.TILE_DEG).toInt(),
            names = listOf("Test Street"),
            nodes = nodes,
            edges = edges,
            lines = emptyList(),
            polys = emptyList(),
            pois = emptyList()
        )
    }

    private fun router() = PedestrianRouter(MapDataStore(File("/tmp/pte-unused-map-dir")))

    private fun place(id: String, name: String, la: Double, lo: Double) =
        SavedLocation(id = id, name = name, lat = la, lon = lo, createdAt = 0L, updatedAt = 0L)

    private fun path(
        id: String,
        from: SavedLocation,
        to: SavedLocation,
        connector: Boolean = false
    ) = UserCreatedPath(
        id = id,
        name = "${from.name} → ${to.name}",
        fromLocationId = from.id,
        fromLat = from.lat,
        fromLon = from.lon,
        toLocationId = to.id,
        toLat = to.lat,
        toLon = to.lon,
        isStreetConnector = connector,
        createdAt = 0L
    )

    // two points inside the block, 40 m apart, 30 m from the nearest street on opposite sides
    private val corner1 = place("p1", "Corner 1", lat(30.0), lon(150.0))
    private val corner2 = place("p2", "Corner 2", lat(70.0), lon(150.0))
    private val gate = place("p3", "Gate", lat(4.0), lon(150.0))
    private val farInside = place("p4", "Far inside", lat(50.0), lon(150.0))
    private val street = place("p5", "On the street", lat(-25.0), lon(150.0))

    @Test
    fun withoutTheCompoundNetworkTheRouteGoesAroundTheBlock() {
        val router = router()
        assertTrue(router.prepareWithTiles(listOf(blockTile())))
        val result = router.route(corner1.lat, corner1.lon, corner2.lat, corner2.lon)
        assertNull(result.error)
        assertTrue("the street route should be the long way round, was ${result.distanceM}", result.distanceM > 300.0)
        assertEquals("no compound edge should be used", 0, result.userPathEdges)
    }

    @Test
    fun theCompoundPathIsUsedWhenItIsThere() {
        val router = router()
        assertTrue(router.prepareWithTiles(listOf(blockTile()), listOf(path("path1", corner1, corner2))))
        val result = router.route(corner1.lat, corner1.lon, corner2.lat, corner2.lon)
        assertNull(result.error)
        assertTrue("the compound route should be the short one, was ${result.distanceM}", result.distanceM < 60.0)
        assertTrue("the route must use the drawn compound path", result.userPathEdges >= 1)
    }

    @Test
    fun aStreetConnectionJoinsTheCompoundToTheStreet() {
        val tile = blockTile()
        val connector = path("conn1", gate, corner2, connector = true)

        // without the connection the compound is an island: the router says so instead of walking
        // the person round the block to a point it cannot reach
        val withoutConnector = router()
        assertTrue(withoutConnector.prepareWithTiles(listOf(tile), listOf(path("path1", corner1, corner2))))
        val island = withoutConnector.route(street.lat, street.lon, corner2.lat, corner2.lon)
        assertEquals(RouteError.COMPOUND_NETWORK_NOT_CONNECTED, island.error)

        val withConnector = router()
        assertTrue(
            withConnector.prepareWithTiles(
                listOf(tile),
                listOf(path("path1", corner1, corner2), connector)
            )
        )
        val throughCompound = withConnector.route(street.lat, street.lon, corner2.lat, corner2.lon)
        assertNull(throughCompound.error)
        assertTrue(
            "the connected route must use the compound, was ${throughCompound.distanceM} m with ${throughCompound.userPathEdges} compound edges",
            throughCompound.userPathEdges >= 2
        )
        assertTrue(
            "the connected route should be short, was ${throughCompound.distanceM} m",
            throughCompound.distanceM < 160.0
        )

        val status = CompoundNetworkCheck.status(listOf(tile), connector)
        assertTrue("the connection reaches the street and must be reported as joined", status.joined)
        assertNotNull(status.gapM)
        assertTrue("the gap to the street is a few metres, was ${status.gapM}", (status.gapM ?: 99.0) <= 6.0)
    }

    @Test
    fun aConnectionThatStopsShortOfTheStreetIsReportedNotInvented() {
        val tile = blockTile()
        val short = path("conn2", farInside, corner2, connector = true)
        val status = CompoundNetworkCheck.status(listOf(tile), short)
        assertTrue("a connection 40 m from the nearest street is not joined", !status.joined)
        val nearest = status.nearestStreetM ?: -1.0
        assertTrue(
            "the distance to the nearest street must be stated and must be beyond the join radius, was $nearest",
            nearest > 12.0 && nearest < 60.0
        )

        // and the router must not quietly join it either: the compound stays an island
        val router = router()
        assertTrue(
            router.prepareWithTiles(
                listOf(tile),
                listOf(path("path1", corner1, corner2), short)
            )
        )
        val result = router.route(street.lat, street.lon, corner2.lat, corner2.lon)
        assertEquals(RouteError.COMPOUND_NETWORK_NOT_CONNECTED, result.error)
    }

    @Test
    fun theCompoundAloneIsEnoughWhenNoMapCoversTheArea() {
        val router = router()
        assertTrue(
            "a compound with paths must still be routable with no map package",
            router.prepareWithTiles(emptyList(), listOf(path("path1", corner1, corner2)))
        )
        val result = router.route(corner1.lat, corner1.lon, corner2.lat, corner2.lon)
        assertNull(result.error)
        assertTrue("the compound route is the drawn 40 m, was ${result.distanceM}", result.distanceM in 35.0..45.0)

        val empty = router()
        assertTrue("nothing at all still means no map data", !empty.prepareWithTiles(emptyList()))
        assertEquals(RouteError.NO_MAP_DATA, empty.route(corner1.lat, corner1.lon, corner2.lat, corner2.lon).error)
    }
}
