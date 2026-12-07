package com.pointtracker.egypt

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pointtracker.egypt.data.map.RegionPackage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The one path that cannot be faked: the app asks the published release for a real map package,
 * checks it against the checksum in its own catalogue, opens it, and records it as installed.
 * Runs only with the instrumentation argument downloadE2e=true, because it needs the network.
 */
@RunWith(AndroidJUnit4::class)
class MapDownloadE2ETest {

    @Test
    fun downloadsAndVerifiesARealPackageFromThePublishedRelease() = runBlocking {
        assumeTrue(
            "network test: pass -e downloadE2e true",
            InstrumentationRegistry.getArguments().getString("downloadE2e") == "true"
        )

        val repo = PointTrackerApp.get().mapPackages
        val entry = repo.bundledCatalog().firstOrNull { it.id == "port-said" }
        assertNotNull("the bundled catalogue must list port-said", entry)
        entry!!
        assertEquals(1_150_742L, entry.sizeBytes)
        assertTrue("catalogue entry must carry a checksum", entry.sha256.isNotBlank())

        val result = repo.download(entry)
        assertTrue(
            "download failed: " + (result.exceptionOrNull()?.message ?: "no message"),
            result.isSuccess
        )

        val file = repo.packageFile(entry.id)
        assertTrue("package file is missing after the download", file.exists())
        assertEquals(entry.sizeBytes, file.length())
        assertEquals(entry.sha256, repo.sha256(file))

        RegionPackage(file).use { pkg ->
            assertTrue("the downloaded package holds no map tiles", pkg.manifest.tiles.isNotEmpty())
            assertTrue("the package does not cover Port Said", pkg.contains(31.26, 32.30))
        }

        val row = repo.allPackages().firstOrNull { it.id == entry.id }
        assertEquals("installed", row?.state)
        assertEquals(entry.sizeBytes, row?.installedSizeBytes)

        val verified = repo.verify(entry.id)
        assertTrue("verify said: " + verified.second, verified.first)
    }
}
