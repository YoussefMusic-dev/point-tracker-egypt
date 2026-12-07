package com.pointtracker.egypt.export

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.data.db.AppDatabase
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.data.db.UserCreatedPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportResult(
    val placesAdded: Int,
    val pathsAdded: Int,
    val skipped: Int,
    /** What happened, as a code the screen turns into words in the language on screen. */
    val notice: ImportNotice,
    val detail: String = ""
)

enum class ImportNotice {
    IMPORTED,
    NO_PLACES,
    COULD_NOT_READ,
    RESTORED,
    COULD_NOT_READ_BACKUP,
    RESTORE_FAILED
}

/**
 * Import and export. Saved places keep their exact stored coordinates in every format; nothing is
 * rounded on the way out or on the way back in.
 */
object ImportExport {

    fun exportGpx(context: Context, uri: Uri, places: List<SavedLocation>): Result<Int> = runCatching {
        val out: OutputStream = context.contentResolver.openOutputStream(uri)
            ?: error("Cannot open the chosen file for writing")
        out.use { stream ->
            stream.write(
                """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="Point Tracker Egypt" xmlns="http://www.topografix.com/GPX/1/1">
""".toByteArray()
            )
            for (place in places) {
                val name = escapeXml(place.name)
                val desc = escapeXml(place.notes.ifBlank { place.description })
                val body = StringBuilder()
                body.append("""  <wpt lat="${Geo.formatCoord(place.lat)}" lon="${Geo.formatCoord(place.lon)}">""")
                body.append("\n    <name>").append(name).append("</name>")
                if (desc.isNotBlank()) body.append("\n    <desc>").append(desc).append("</desc>")
                place.altitudeM?.let { body.append("\n    <ele>").append(it).append("</ele>") }
                body.append("\n    <time>").append(java.time.Instant.ofEpochMilli(place.createdAt).toString()).append("</time>")
                body.append("\n  </wpt>\n")
                stream.write(body.toString().toByteArray())
            }
            stream.write("</gpx>\n".toByteArray())
        }
        places.size
    }

    fun exportKml(context: Context, uri: Uri, places: List<SavedLocation>): Result<Int> = runCatching {
        val out = context.contentResolver.openOutputStream(uri)
            ?: error("Cannot open the chosen file for writing")
        out.use { stream ->
            stream.write(
                """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2"><Document>
""".toByteArray()
            )
            for (place in places) {
                val body = StringBuilder()
                body.append("  <Placemark>\n    <name>").append(escapeXml(place.name)).append("</name>\n")
                if (place.notes.isNotBlank()) {
                    body.append("    <description>").append(escapeXml(place.notes)).append("</description>\n")
                }
                body.append("    <Point><coordinates>")
                    .append(Geo.formatCoord(place.lon)).append(",")
                    .append(Geo.formatCoord(place.lat))
                    .append(place.altitudeM?.let { ",$it" } ?: "")
                    .append("</coordinates></Point>\n  </Placemark>\n")
                stream.write(body.toString().toByteArray())
            }
            stream.write("</Document></kml>\n".toByteArray())
        }
        places.size
    }

    fun exportGeoJson(context: Context, uri: Uri, places: List<SavedLocation>): Result<Int> = runCatching {
        val features = JSONArray()
        for (place in places) {
            val feature = JSONObject()
            feature.put("type", "Feature")
            val properties = JSONObject()
            properties.put("name", place.name)
            properties.put("description", place.description)
            properties.put("notes", place.notes)
            properties.put("tags", place.tags)
            properties.put("category", place.categoryId ?: "")
            properties.put("building", place.buildingLabel ?: "")
            properties.put("zone", place.zoneLabel ?: "")
            properties.put("floor", place.floorLabel ?: "")
            properties.put("entrance", place.entranceLabel ?: "")
            properties.put("accuracyM", place.recordedAccuracyM?.toDouble() ?: JSONObject.NULL)
            properties.put("createdAt", place.createdAt)
            feature.put("properties", properties)
            val geometry = JSONObject()
            geometry.put("type", "Point")
            geometry.put(
                "coordinates",
                JSONArray().put(place.lon).put(place.lat)
            )
            feature.put("geometry", geometry)
            features.put(feature)
        }
        val root = JSONObject()
        root.put("type", "FeatureCollection")
        root.put("features", features)
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(root.toString(2).toByteArray())
        } ?: error("Cannot open the chosen file for writing")
        places.size
    }

    fun exportCsv(context: Context, uri: Uri, places: List<SavedLocation>): Result<Int> = runCatching {
        val header = "name,description,lat,lon,altitude,accuracy_m,category,building,floor,zone,entrance,tags,notes,created_at\n"
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            stream.write(header.toByteArray())
            for (place in places) {
                val line = listOf(
                    place.name,
                    place.description,
                    Geo.formatCoord(place.lat),
                    Geo.formatCoord(place.lon),
                    place.altitudeM?.toString() ?: "",
                    place.recordedAccuracyM?.toString() ?: "",
                    place.categoryId ?: "",
                    place.buildingLabel ?: "",
                    place.floorLabel ?: "",
                    place.zoneLabel ?: "",
                    place.entranceLabel ?: "",
                    place.tags,
                    place.notes,
                    place.createdAt.toString()
                ).joinToString(",") { csvCell(it) } + "\n"
                stream.write(line.toByteArray())
            }
        } ?: error("Cannot open the chosen file for writing")
        places.size
    }

    suspend fun exportBackup(context: Context, uri: Uri, db: AppDatabase): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
        val json = JSONObject()
        val places = JSONArray()
        for (place in db.savedLocationDao().all()) {
            places.put(placeToJson(place))
        }
        json.put("format", "point-tracker-egypt-backup")
        json.put("version", 1)
        json.put("createdAt", System.currentTimeMillis())
        json.put("places", places)
        val paths = JSONArray()
        for (path in db.userPathDao().all()) {
            paths.put(
                JSONObject().apply {
                    put("name", path.name)
                    put("compoundId", path.compoundId ?: "")
                    put("fromLocationId", path.fromLocationId ?: "")
                    put("fromLat", path.fromLat)
                    put("fromLon", path.fromLon)
                    put("toLocationId", path.toLocationId ?: "")
                    put("toLat", path.toLat)
                    put("toLon", path.toLon)
                    put("bidirectional", path.bidirectional)
                    put("manualLengthM", path.manualLengthM ?: JSONObject.NULL)
                    put("notes", path.notes)
                    put("accessible", path.accessible)
                    put("restricted", path.restricted)
                    put("stairs", path.stairs)
                    put("isStreetConnector", path.isStreetConnector)
                }
            )
        }
        json.put("paths", paths)
        val compounds = JSONArray()
        for (compound in db.compoundDao().all()) {
            compounds.put(
                JSONObject().apply {
                    put("name", compound.name)
                    put("description", compound.description)
                    put("centerLat", compound.centerLat)
                    put("centerLon", compound.centerLon)
                    put("createdAt", compound.createdAt)
                }
            )
        }
        json.put("compounds", compounds)
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            ZipOutputStream(stream).use { zip ->
                zip.putNextEntry(ZipEntry("point-tracker-backup.json"))
                zip.write(json.toString(2).toByteArray())
                zip.closeEntry()
                val photoDir = File(context.filesDir, "photos")
                photoDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.length() < 8_000_000) {
                        zip.putNextEntry(ZipEntry("photos/${file.name}"))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        } ?: error("Cannot open the chosen file for writing")
        places.length()
        }
    }

    suspend fun importFile(context: Context, uri: Uri, db: AppDatabase): ImportResult =
        withContext(Dispatchers.IO) {
            val name = uri.lastPathSegment?.lowercase() ?: ""
            val text = context.contentResolver.openInputStream(uri)?.use { input: InputStream ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: return@withContext ImportResult(0, 0, 0, ImportNotice.COULD_NOT_READ)

            val parsed = when {
                name.endsWith(".gpx") || text.contains("<gpx") -> parseGpx(text)
                name.endsWith(".kml") || text.contains("<kml") -> parseKml(text)
                name.endsWith(".geojson") || name.endsWith(".json") || text.trimStart().startsWith("{") -> parseGeoJson(text)
                name.endsWith(".csv") || text.lineSequence().firstOrNull()?.contains("lat") == true -> parseCsv(text)
                else -> emptyList()
            }
            if (parsed.isEmpty()) {
                return@withContext ImportResult(0, 0, 0, ImportNotice.NO_PLACES)
            }
            var added = 0
            var skipped = 0
            val existing = db.savedLocationDao().all()
            for (candidate in parsed) {
                if (candidate.name.isBlank() || candidate.lat !in -90.0..90.0 || candidate.lon !in -180.0..180.0) {
                    skipped++
                    continue
                }
                // identical name and identical coordinates means the same record, not a nearby one
                val duplicate = existing.any {
                    it.name == candidate.name && it.lat == candidate.lat && it.lon == candidate.lon
                }
                if (duplicate) {
                    skipped++
                    continue
                }
                db.savedLocationDao().upsert(
                    candidate.copy(id = UUID.randomUUID().toString(), createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
                )
                added++
            }
            ImportResult(added, 0, skipped, ImportNotice.IMPORTED)
        }

    suspend fun restoreBackup(context: Context, uri: Uri, db: AppDatabase): ImportResult =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    ZipInputStream(input).use { zip ->
                        var entry: ZipEntry? = zip.nextEntry
                        var places = 0
                        while (entry != null) {
                            if (entry.name == "point-tracker-backup.json") {
                                val text = zip.readBytes().toString(Charsets.UTF_8)
                                val root = JSONObject(text)
                                val array = root.optJSONArray("places") ?: JSONArray()
                                val photoDir = File(context.filesDir, "photos").apply { mkdirs() }
                                for (i in 0 until array.length()) {
                                    val o = array.getJSONObject(i)
                                    db.savedLocationDao().upsert(
                                        SavedLocation(
                                            id = UUID.randomUUID().toString(),
                                            name = o.optString("name"),
                                            description = o.optString("description"),
                                            categoryId = o.optString("category").ifBlank { null },
                                            tags = o.optString("tags"),
                                            notes = o.optString("notes"),
                                            colorArgb = o.optInt("colorArgb", 0xFF1E88E5.toInt()),
                                            lat = o.getDouble("lat"),
                                            lon = o.getDouble("lon"),
                                            altitudeM = if (o.has("altitudeM") && !o.isNull("altitudeM")) o.getDouble("altitudeM") else null,
                                            recordedAccuracyM = if (o.has("accuracyM") && !o.isNull("accuracyM")) o.getDouble("accuracyM").toFloat() else null,
                                            buildingLabel = o.optString("building").ifBlank { null },
                                            floorLabel = o.optString("floor").ifBlank { null },
                                            zoneLabel = o.optString("zone").ifBlank { null },
                                            entranceLabel = o.optString("entrance").ifBlank { null },
                                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    )
                                    places++
                                }
                            } else if (entry.name.startsWith("photos/")) {
                                val photoDir = File(context.filesDir, "photos").apply { mkdirs() }
                                val target = File(photoDir, entry.name.removePrefix("photos/"))
                                target.outputStream().use { zip.copyTo(it) }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                        return@withContext ImportResult(places, 0, 0, ImportNotice.RESTORED)
                    }
                }
                ImportResult(0, 0, 0, ImportNotice.COULD_NOT_READ_BACKUP)
            } catch (t: Throwable) {
                ImportResult(0, 0, 0, ImportNotice.RESTORE_FAILED, detail = t.message ?: "")
            }
        }

    private fun placeToJson(place: SavedLocation): JSONObject = JSONObject().apply {
        put("name", place.name)
        put("description", place.description)
        put("category", place.categoryId ?: "")
        put("tags", place.tags)
        put("notes", place.notes)
        put("colorArgb", place.colorArgb)
        put("lat", place.lat)
        put("lon", place.lon)
        put("altitudeM", place.altitudeM ?: JSONObject.NULL)
        put("accuracyM", place.recordedAccuracyM?.toDouble() ?: JSONObject.NULL)
        put("building", place.buildingLabel ?: "")
        put("floor", place.floorLabel ?: "")
        put("zone", place.zoneLabel ?: "")
        put("entrance", place.entranceLabel ?: "")
        put("createdAt", place.createdAt)
    }

    private fun parseGpx(text: String): List<SavedLocation> {
        val out = ArrayList<SavedLocation>()
        try {
            val parser = Xml.newPullParser()
            parser.setInput(text.reader())
            var event = parser.eventType
            var lat = 0.0
            var lon = 0.0
            var ele: Double? = null
            var name: String? = null
            var desc: String? = null
            var inPoint = false
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                        "wpt", "trkpt", "rtept" -> {
                            inPoint = true
                            lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                            lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                            ele = null
                            name = null
                            desc = null
                        }
                        "ele" -> if (inPoint) ele = parser.nextText().toDoubleOrNull()
                        "name" -> if (inPoint) name = parser.nextText()
                        "desc" -> if (inPoint) desc = parser.nextText()
                    }
                    XmlPullParser.END_TAG -> if (parser.name.lowercase() in listOf("wpt", "trkpt", "rtept")) {
                        inPoint = false
                        out.add(
                            SavedLocation(
                                id = UUID.randomUUID().toString(),
                                name = name ?: "Imported point",
                                description = desc ?: "",
                                lat = lat,
                                lon = lon,
                                altitudeM = ele,
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                }
                event = parser.next()
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun parseKml(text: String): List<SavedLocation> {
        val out = ArrayList<SavedLocation>()
        try {
            val parser = Xml.newPullParser()
            parser.setInput(text.reader())
            var event = parser.eventType
            var name: String? = null
            var description: String? = null
            var lat = 0.0
            var lon = 0.0
            var alt: Double? = null
            var havePoint = false
            var inPlacemark = false
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase()) {
                        "placemark" -> {
                            inPlacemark = true
                            name = null
                            description = null
                            havePoint = false
                        }
                        "name" -> if (inPlacemark) name = parser.nextText()
                        "description" -> if (inPlacemark) description = parser.nextText()
                        "coordinates" -> if (inPlacemark) {
                            val raw = parser.nextText().trim()
                            val first = raw.split(Regex("\\s+")).firstOrNull() ?: ""
                            val parts = first.split(",")
                            if (parts.size >= 2) {
                                lon = parts[0].toDoubleOrNull() ?: 0.0
                                lat = parts[1].toDoubleOrNull() ?: 0.0
                                alt = parts.getOrNull(2)?.toDoubleOrNull()
                                havePoint = true
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> if (parser.name.lowercase() == "placemark") {
                        inPlacemark = false
                        if (havePoint) {
                            out.add(
                                SavedLocation(
                                    id = UUID.randomUUID().toString(),
                                    name = name ?: "Imported place",
                                    description = description ?: "",
                                    lat = lat,
                                    lon = lon,
                                    altitudeM = alt,
                                    createdAt = System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun parseGeoJson(text: String): List<SavedLocation> {
        val out = ArrayList<SavedLocation>()
        try {
            val root = JSONObject(text)
            val features = when {
                root.has("features") -> root.getJSONArray("features")
                root.optString("type") == "Feature" -> JSONArray().put(root)
                else -> JSONArray()
            }
            for (i in 0 until features.length()) {
                val feature = features.getJSONObject(i)
                val geometry = feature.optJSONObject("geometry") ?: continue
                if (geometry.optString("type") != "Point") continue
                val coords = geometry.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val properties = feature.optJSONObject("properties") ?: JSONObject()
                out.add(
                    SavedLocation(
                        id = UUID.randomUUID().toString(),
                        name = properties.optString("name").ifBlank { "Imported point" },
                        description = properties.optString("description"),
                        notes = properties.optString("notes"),
                        tags = properties.optString("tags"),
                        lat = coords.getDouble(1),
                        lon = coords.getDouble(0),
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun parseCsv(text: String): List<SavedLocation> {
        val out = ArrayList<SavedLocation>()
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return out
        val header = splitCsv(lines.first()).map { it.trim().lowercase() }
        val nameIdx = header.indexOfFirst { it == "name" || it == "title" }
        val latIdx = header.indexOfFirst { it == "lat" || it == "latitude" }
        val lonIdx = header.indexOfFirst { it == "lon" || it == "lng" || it == "longitude" }
        val notesIdx = header.indexOf("notes")
        if (latIdx < 0 || lonIdx < 0) return out
        for (line in lines.drop(1)) {
            val cells = splitCsv(line)
            val lat = cells.getOrNull(latIdx)?.toDoubleOrNull() ?: continue
            val lon = cells.getOrNull(lonIdx)?.toDoubleOrNull() ?: continue
            out.add(
                SavedLocation(
                    id = UUID.randomUUID().toString(),
                    name = (if (nameIdx >= 0) cells.getOrNull(nameIdx) else null)?.ifBlank { null } ?: "Imported place",
                    notes = if (notesIdx >= 0) cells.getOrNull(notesIdx) ?: "" else "",
                    lat = lat,
                    lon = lon,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return out
    }

    private fun splitCsv(line: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    out.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        out.add(current.toString())
        return out
    }

    private fun csvCell(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
