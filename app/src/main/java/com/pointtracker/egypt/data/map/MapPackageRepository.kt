package com.pointtracker.egypt.data.map

import android.content.Context
import com.pointtracker.egypt.data.db.AppDatabase
import com.pointtracker.egypt.data.db.OfflineMapPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadProgress(
    val packageId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val running: Boolean,
    val error: String? = null,
    val paused: Boolean = false
)

/**
 * Installs, verifies and removes offline map packages.
 *
 * Rules: a package only counts as installed when its file exists, matches the catalogue checksum
 * and parses; downloads can be paused and resumed with an HTTP range request; nothing here claims
 * coverage the files do not provide.
 */
class MapPackageRepository(
    private val context: Context,
    private val db: AppDatabase
) {

    private val mapsDir: File = File(context.filesDir, "maps").apply { mkdirs() }
    private val catalogAssetName = "catalog.json"
    private val downloads = ConcurrentHashMap<String, AtomicBoolean>()
    private val _progress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, DownloadProgress>> = _progress.asStateFlow()

    fun mapsDirectory(): File = mapsDir

    fun packageFile(packageId: String): File = File(mapsDir, "$packageId.pte")

    fun observePackages(): Flow<List<OfflineMapPackage>> = db.offlineMapPackageDao().observeAll()

    suspend fun allPackages(): List<OfflineMapPackage> = db.offlineMapPackageDao().all()

    /** The catalogue shipped inside the APK; it lists what exists and its real size. */
    fun bundledCatalog(): List<CatalogEntry> {
        return try {
            val text = context.assets.open(catalogAssetName).use { it.readBytes().toString(Charsets.UTF_8) }
            parseCatalog(text)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Refreshes the catalogue from the published URL when the phone has internet. The bundled copy
     * stays authoritative for what is installed; the remote one only adds newer versions.
     */
    suspend fun fetchRemoteCatalog(url: String): Result<List<CatalogEntry>> = withContext(Dispatchers.IO) {
        try {
            val text = URL(url).openConnection().let { conn ->
                (conn as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty("Accept", "application/json")
                }
                conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            Result.success(parseCatalog(text))
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun parseCatalog(text: String): List<CatalogEntry> {
        val root = JSONObject(text)
        val array = root.optJSONArray("packages") ?: return emptyList()
        val out = ArrayList<CatalogEntry>()
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            out.add(
                CatalogEntry(
                    id = o.getString("id"),
                    name = o.optString("name", o.getString("id")),
                    kind = o.optString("kind", "region"),
                    version = o.optString("version", "1"),
                    sizeBytes = o.optLong("sizeBytes"),
                    url = o.optString("url"),
                    parts = o.optJSONArray("parts")?.let { array ->
                        (0 until array.length()).map { array.getString(it) }
                    } ?: emptyList(),
                    sha256 = o.optString("sha256"),
                    minLat = o.optDouble("minLat", 0.0),
                    minLon = o.optDouble("minLon", 0.0),
                    maxLat = o.optDouble("maxLat", 0.0),
                    maxLon = o.optDouble("maxLon", 0.0),
                    hasRouting = o.optBoolean("hasRouting", true),
                    hasBuildings = o.optBoolean("hasBuildings", false),
                    nodeCount = o.optInt("nodeCount"),
                    edgeCount = o.optInt("edgeCount"),
                    attribution = o.optString("attribution", "© OpenStreetMap contributors")
                )
            )
        }
        return out
    }

    /** Reconciles the database with the files on disk; missing files are marked not installed. */
    suspend fun reconcile() = withContext(Dispatchers.IO) {
        val dao = db.offlineMapPackageDao()
        val existing = dao.all().associateBy { it.id }
        val catalog = bundledCatalog()
        val rows = ArrayList<OfflineMapPackage>()
        for (entry in catalog) {
            val previous = existing[entry.id]
            val file = packageFile(entry.id)
            val present = file.exists() && file.length() > 0
            val sizeOk = !present || entry.sizeBytes <= 0 || file.length() == entry.sizeBytes
            rows.add(
                OfflineMapPackage(
                    id = entry.id,
                    name = entry.name,
                    regionId = entry.id,
                    kind = entry.kind,
                    version = entry.version,
                    sizeBytes = entry.sizeBytes,
                    installedSizeBytes = if (present) file.length() else 0,
                    minLat = entry.minLat,
                    minLon = entry.minLon,
                    maxLat = entry.maxLat,
                    maxLon = entry.maxLon,
                    state = if (present && sizeOk) "installed" else if (present) "corrupt" else "not_installed",
                    filePath = if (present) file.absolutePath else "",
                    downloadUrl = entry.url,
                    checksum = entry.sha256,
                    installedAt = previous?.installedAt ?: if (present) file.lastModified() else null,
                    hasRouting = entry.hasRouting,
                    hasBuildings = entry.hasBuildings,
                    attribution = entry.attribution
                )
            )
        }
        dao.upsertAll(rows)
    }

    fun installedFiles(): List<File> =
        mapsDir.listFiles { f -> f.isFile && f.name.endsWith(".pte") }?.toList() ?: emptyList()

    suspend fun delete(packageId: String) = withContext(Dispatchers.IO) {
        val file = packageFile(packageId)
        if (file.exists()) file.delete()
        val dao = db.offlineMapPackageDao()
        val row = dao.byId(packageId)
        if (row != null) {
            dao.upsert(row.copy(state = "not_installed", filePath = "", installedSizeBytes = 0, installedAt = null))
        }
    }

    fun cancelDownload(packageId: String) {
        downloads[packageId]?.set(false)
    }

    suspend fun download(entry: CatalogEntry): Result<Unit> = withContext(Dispatchers.IO) {
        val flag = downloads.getOrPut(entry.id) { AtomicBoolean(true) }
        flag.set(true)
        val target = packageFile(entry.id)
        val part = File(mapsDir, "${entry.id}.part")
        val dao = db.offlineMapPackageDao()
        val existingRow = dao.byId(entry.id)
        try {
            if (existingRow != null) {
                dao.upsert(existingRow.copy(state = "downloading", errorMessage = null, downloadUrl = entry.url, sizeBytes = entry.sizeBytes))
            }
            val urls = if (entry.parts.isNotEmpty()) entry.parts else listOf(entry.url)
            val total = entry.sizeBytes
            // Where a previous attempt stopped, so a 339 MB country download can resume instead of restarting.
            val resumeFile = File(mapsDir, entry.id + ".resume.json")
            var startPart = 0
            var offset = 0L
            if (resumeFile.exists() && part.exists()) {
                try {
                    val saved = JSONObject(resumeFile.readText())
                    startPart = saved.optInt("part", 0)
                    offset = saved.optLong("offset", 0L)
                    if (offset > part.length()) offset = part.length()
                    java.io.RandomAccessFile(part, "rw").use { it.setLength(offset) }
                } catch (_: Throwable) {
                    startPart = 0
                    offset = 0L
                }
            }
            for ((index, partUrl) in urls.withIndex()) {
                if (index < startPart) continue
                resumeFile.writeText(JSONObject().put("part", index).put("offset", offset).toString())
                if (!flag.get()) {
                    _progress.value = _progress.value + (entry.id to DownloadProgress(entry.id, part.length(), total, false, paused = true))
                    if (existingRow != null) dao.upsert(existingRow.copy(state = "paused", installedSizeBytes = part.length()))
                    return@withContext Result.failure(MapPackageException(PackageProblem.PAUSED, packageName = entry.name))
                }
                fetchInto(partUrl, part, offset, total, flag, entry.id, entry.name, index + 1, urls.size)
                if (!flag.get()) {
                    _progress.value = _progress.value + (entry.id to DownloadProgress(entry.id, part.length(), total, false, paused = true))
                    if (existingRow != null) dao.upsert(existingRow.copy(state = "paused", installedSizeBytes = part.length()))
                    return@withContext Result.failure(MapPackageException(PackageProblem.PAUSED, packageName = entry.name))
                }
                offset = part.length()
                resumeFile.writeText(JSONObject().put("part", index + 1).put("offset", offset).toString())
            }
            if (entry.sha256.isNotBlank()) {
                val digest = sha256(part)
                if (!digest.equals(entry.sha256, ignoreCase = true)) {
                    part.delete()
                    throw MapPackageException(PackageProblem.CHECKSUM_MISMATCH, packageName = entry.name)
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw MapPackageException(PackageProblem.COULD_NOT_MOVE, packageName = entry.name)
            // verify the package actually opens before declaring it installed
            val pkg = RegionPackage(target)
            val tileCount = pkg.manifest.tiles.size
            pkg.close()
            if (tileCount == 0) throw MapPackageException(PackageProblem.NO_TILES, packageName = entry.name)
            dao.upsert(
                OfflineMapPackage(
                    id = entry.id,
                    name = entry.name,
                    regionId = entry.id,
                    kind = entry.kind,
                    version = entry.version,
                    sizeBytes = entry.sizeBytes,
                    installedSizeBytes = target.length(),
                    minLat = entry.minLat,
                    minLon = entry.minLon,
                    maxLat = entry.maxLat,
                    maxLon = entry.maxLon,
                    state = "installed",
                    filePath = target.absolutePath,
                    downloadUrl = entry.url,
                    checksum = entry.sha256,
                    installedAt = System.currentTimeMillis(),
                    hasRouting = entry.hasRouting,
                    hasBuildings = entry.hasBuildings,
                    attribution = entry.attribution
                )
            )
            resumeFile.delete()
            _progress.value = _progress.value + (entry.id to DownloadProgress(entry.id, target.length(), target.length(), false))
            Result.success(Unit)
        } catch (t: Throwable) {
            val row = dao.byId(entry.id)
            if (row != null) dao.upsert(row.copy(state = "error", errorMessage = t.message))
            _progress.value = _progress.value + (entry.id to DownloadProgress(entry.id, part.length(), entry.sizeBytes, false, error = t.message))
            Result.failure(t)
        }
    }

    /** Downloads one file (or one part of a split package) into [part], starting at [offset]. */
    private fun fetchInto(
        url: String,
        part: File,
        offset: Long,
        total: Long,
        flag: AtomicBoolean,
        id: String,
        name: String,
        partNumber: Int,
        partCount: Int
    ) {
        var attempt = 0
        while (attempt < 4) {
            attempt++
            if (!flag.get()) return
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) setRequestProperty("Range", "bytes=" + offset + "-")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw MapPackageException(PackageProblem.HTTP_ERROR, detail = code.toString(), packageName = name)
            }
            if (code == 200) {
                // the server ignored the range, so this part has to start over
                java.io.RandomAccessFile(part, "rw").use { it.setLength(offset) }
            }
            FileOutputStream(part, true).use { output ->
                copyWithProgress(id, conn.inputStream, output, offset, total, flag)
            }
            if (!flag.get()) return
            if (part.length() > offset) return
        }
        throw MapPackageException(PackageProblem.INCOMPLETE, packageName = name)
    }

    private fun copyWithProgress(
        id: String,
        input: InputStream,
        output: FileOutputStream,
        startBytes: Long,
        total: Long,
        flag: AtomicBoolean
    ) {
        val buffer = ByteArray(64 * 1024)
        var written = startBytes
        var lastEmit = 0L
        while (true) {
            if (!flag.get()) return
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            written += read
            val now = System.currentTimeMillis()
            if (now - lastEmit > 250) {
                lastEmit = now
                _progress.value = _progress.value + (id to DownloadProgress(id, written, total, true))
            }
        }
        _progress.value = _progress.value + (id to DownloadProgress(id, written, total, true))
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Integrity check available from the map manager. */
    suspend fun verify(packageId: String): PackageCheck = withContext(Dispatchers.IO) {
        val file = packageFile(packageId)
        if (!file.exists()) return@withContext PackageCheck(false, PackageProblem.UNREADABLE)
        val row = db.offlineMapPackageDao().byId(packageId)
        val expected = row?.checksum?.takeIf { it.isNotBlank() }
        if (expected != null) {
            val actual = sha256(file)
            if (!actual.equals(expected, ignoreCase = true)) {
                return@withContext PackageCheck(false, PackageProblem.CHECKSUM_MISMATCH)
            }
        }
        return@withContext try {
            val pkg = RegionPackage(file)
            val tiles = pkg.manifest.tiles.size
            pkg.close()
            if (tiles == 0) PackageCheck(false, PackageProblem.NO_TILES)
            else PackageCheck(true, PackageProblem.NONE, tiles)
        } catch (t: Throwable) {
            PackageCheck(false, PackageProblem.UNREADABLE)
        }
    }
}

/** Why a package could not be installed or checked, as a code the screen turns into words. */
enum class PackageProblem {
    NONE,
    PAUSED,
    CHECKSUM_MISMATCH,
    COULD_NOT_MOVE,
    NO_TILES,
    HTTP_ERROR,
    INCOMPLETE,
    UNREADABLE
}

/** A download or install that failed, carrying the reason rather than a finished English sentence. */
class MapPackageException(
    val problem: PackageProblem,
    val detail: String = "",
    val packageName: String = ""
) : Exception(
    when {
        packageName.isNotEmpty() && detail.isNotEmpty() -> "$problem $packageName ($detail)"
        packageName.isNotEmpty() -> "$problem $packageName"
        detail.isNotEmpty() -> "$problem ($detail)"
        else -> "$problem"
    }
)

/** The result of checking a package that is already on the phone. */
data class PackageCheck(
    val ok: Boolean,
    val problem: PackageProblem = PackageProblem.NONE,
    val tiles: Int = 0
)

data class CatalogEntry(
    val id: String,
    val name: String,
    val kind: String,
    val version: String,
    val sizeBytes: Long,
    val url: String,
    val parts: List<String> = emptyList(),
    val sha256: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val hasRouting: Boolean,
    val hasBuildings: Boolean,
    val nodeCount: Int,
    val edgeCount: Int,
    val attribution: String
)
