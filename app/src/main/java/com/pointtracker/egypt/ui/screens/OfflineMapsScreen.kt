package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.data.db.OfflineMapPackage
import com.pointtracker.egypt.data.map.CatalogEntry
import com.pointtracker.egypt.data.map.DownloadProgress
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointGreen
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.kindLabel
import com.pointtracker.egypt.ui.ltr
import com.pointtracker.egypt.ui.packageLabel
import com.pointtracker.egypt.ui.tr
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsScreen(
    catalog: List<CatalogEntry>,
    installed: List<OfflineMapPackage>,
    progress: Map<String, DownloadProgress>,
    onDownload: (CatalogEntry) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    onVerify: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    var pendingDelete by remember { mutableStateOf<OfflineMapPackage?>(null) }
    val installedIds = installed.filter { it.state == "installed" }.map { it.id }.toSet()
    val totalBytes = installed.filter { it.state == "installed" }.sumOf { it.installedSizeBytes }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Offline maps", "الخرائط دون اتصال")) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                        }
                    }
                },
                actions = {
                    OutlinedButton(onClick = onRefresh, modifier = Modifier.padding(end = 8.dp)) {
                        Text(tr("Refresh", "تحديث"))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(tr("Installed offline data", "البيانات الجاهزة على الهاتف"), style = MaterialTheme.typography.titleMedium)
                    KeyValueRow(
                        tr("Total on this phone", "الإجمالي على الهاتف"),
                        ltr(String.format(Locale.US, "%.1f MB", totalBytes / 1_000_000.0))
                    )
                    KeyValueRow(tr("Packages installed", "الحزم الجاهزة"), installedIds.size.toString())
                    Spacer(Modifier.height(6.dp))
                    CoverageBox(installed.filter { it.state == "installed" })
                    Spacer(Modifier.height(6.dp))
                    Text(
                        tr(
                            "Map data © OpenStreetMap contributors, ODbL 1.0. Each package contains the street geometry and the pedestrian routing network for its area. A package only counts as installed when its file is on the phone and passes its checksum.",
                            "بيانات الخريطة © مساهمو OpenStreetMap، رخصة " + ltr("ODbL 1.0.") + " كل حزمة تحتوي شكل الشوارع وشبكة مسارات المشي لمنطقتها. لا تُحتسب الحزمة جاهزة إلا إذا كان ملفها على الهاتف ومطابقاً لبصمتها."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (installedIds.isEmpty()) {
                InfoBanner(
                    tr(
                        "Nothing is installed yet, so the map is empty and routing cannot run. Install Egypt for the whole country, or your city for a much smaller download.",
                        "لا توجد بيانات جاهزة بعد، لذلك الخريطة فارغة والتوجيه لا يعمل. حمّل مصر كلها، أو مدينتك وحدها لحجم أصغر بكثير."
                    ),
                    color = PointRed
                )
                Spacer(Modifier.height(10.dp))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(catalog, key = { it.id }) { entry ->
                    val row = installed.firstOrNull { it.id == entry.id }
                    val state = row?.state ?: "not_installed"
                    val prog = progress[entry.id]
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(packageLabel(entry.id, entry.name), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        ltr(String.format(Locale.US, "%.1f MB", entry.sizeBytes / 1_000_000.0)) +
                                            " · " + kindLabel(entry.kind),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        when (state) {
                                            "installed" -> tr("Installed and verified", "جاهزة ومُتحقق منها")
                                            "downloading" -> tr("Downloading", "جاري التحميل")
                                            "paused" -> tr("Paused", "متوقف مؤقتاً")
                                            "error" -> tr("Download failed", "فشل التحميل")
                                            "corrupt" -> tr("File present but incomplete", "الملف موجود لكنه غير مكتمل")
                                            else -> tr("Not installed", "غير جاهزة")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (state) {
                                            "installed" -> PointGreen
                                            "error", "corrupt" -> PointRed
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Column {
                                    if (state == "installed") {
                                        OutlinedButton(onClick = { onVerify(entry.id) }) {
                                            Text(tr("Verify", "تحقق"))
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        OutlinedButton(onClick = { pendingDelete = row }) {
                                            Text(tr("Delete", "حذف"), color = PointRed)
                                        }
                                    } else if (prog?.running == true) {
                                        OutlinedButton(onClick = { onCancel(entry.id) }) {
                                            Text(tr("Pause", "إيقاف"))
                                        }
                                    } else {
                                        Button(onClick = { onDownload(entry) }) {
                                            Text(
                                                if (state == "paused" || state == "error")
                                                    tr("Resume", "متابعة")
                                                else tr("Download", "تحميل")
                                            )
                                        }
                                    }
                                }
                            }
                            if (prog != null && prog.running) {
                                Spacer(Modifier.height(6.dp))
                                val fraction = if (prog.totalBytes > 0)
                                    (prog.bytesDownloaded.toFloat() / prog.totalBytes).coerceIn(0f, 1f) else 0f
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    ltr(String.format(
                                        Locale.US, "%.1f / %.1f MB",
                                        prog.bytesDownloaded / 1_000_000.0,
                                        prog.totalBytes / 1_000_000.0
                                    )),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (prog?.error != null) {
                                Text(prog.error, style = MaterialTheme.typography.labelSmall, color = PointRed)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { row ->
        ConfirmDialog(
            title = tr("Delete this map data?", "حذف بيانات هذه الخريطة؟"),
            text = tr(
                "“${row.name}” will be removed from the phone. The map and routing for that area stop working until you download it again.",
                "ستُحذف «${row.name}» من الهاتف. الخريطة والتوجيه في تلك المنطقة سيتوقفان حتى تعيد التحميل."
            ),
            onConfirm = {
                onDelete(row.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

/** Draws the real bounding boxes of the installed packages, so coverage is never implied. */
@Composable
private fun CoverageBox(installed: List<OfflineMapPackage>) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = Color(0xFFE7EDF3), size = size)
            if (installed.isEmpty()) return@Canvas
            val minLat = 22.0
            val maxLat = 31.9
            val minLon = 24.5
            val maxLon = 37.0
            for (pkg in installed) {
                val x0 = ((pkg.minLon - minLon) / (maxLon - minLon) * size.width).toFloat()
                val x1 = ((pkg.maxLon - minLon) / (maxLon - minLon) * size.width).toFloat()
                val y0 = ((maxLat - pkg.maxLat) / (maxLat - minLat) * size.height).toFloat()
                val y1 = ((maxLat - pkg.minLat) / (maxLat - minLat) * size.height).toFloat()
                drawRect(
                    color = PointBlue.copy(alpha = 0.35f),
                    topLeft = Offset(x0, y0),
                    size = Size((x1 - x0).coerceAtLeast(2f), (y1 - y0).coerceAtLeast(2f))
                )
                drawRect(
                    color = PointBlue,
                    topLeft = Offset(x0, y0),
                    size = Size((x1 - x0).coerceAtLeast(2f), (y1 - y0).coerceAtLeast(2f)),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                )
            }
        }
    }
}
