package com.pointtracker.egypt.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pointtracker.egypt.core.Geo
import com.pointtracker.egypt.core.SeparationConfidence
import com.pointtracker.egypt.data.db.SavedLocation
import com.pointtracker.egypt.location.LocationState
import com.pointtracker.egypt.ui.PrecisionSession
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.theme.PointAmber
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointGreen
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.distanceText
import com.pointtracker.egypt.ui.accuracyText
import com.pointtracker.egypt.ui.tr
import kotlin.math.cos
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrecisionScreen(
    locationState: LocationState,
    session: PrecisionSession,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSave: (name: String, lat: Double, lon: Double, accuracy: Float) -> Unit
) {
    var showSave by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val position = locationState.displayed

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Precision recording", "تسجيل دقيق")) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            SectionCard(title = tr("Current signal", "الإشارة الحالية")) {
                Text(
                    accuracyText(position?.accuracyM),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        position == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        position.accuracyM <= 5f -> PointGreen
                        position.accuracyM <= 12f -> PointAmber
                        else -> PointRed
                    }
                )
                KeyValueRow(tr("Satellites used", "أقمار مستخدمة"), "${locationState.satellitesUsed} / ${locationState.satellitesVisible}")
                KeyValueRow(
                    tr("Position", "الموقع"),
                    position?.let { Geo.formatLatLon(it.lat, it.lon) } ?: "--",
                    mono = true
                )
                KeyValueRow(
                    tr("Provider", "المصدر"),
                    position?.provider ?: "--"
                )
                if (position?.isMock == true) {
                    InfoBanner(
                        tr("This is a simulated position, not real GPS.", "هذا موقع محاكى وليس GPS حقيقياً."),
                        color = PointRed
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            SectionCard(title = tr("Averaging", "المتوسط")) {
                Text(
                    tr(
                        "Averaging repeated fixes narrows random noise. It cannot remove a systematic offset from buildings or walls, and it is not a claim of accuracy.",
                        "أخذ متوسط قراءات متكررة يقلل التشتت العشوائي فقط. لا يزيل الانحراف الناتج عن المباني أو الجدران، وليس ادعاءً بدقة أعلى."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                KeyValueRow(tr("Samples", "القراءات"), "${session.count} / ${session.target}")
                if (session.count > 0) {
                    KeyValueRow(tr("Mean position", "متوسط الموقع"), Geo.formatLatLon(session.meanLat, session.meanLon), mono = true)
                    KeyValueRow(tr("Best accuracy seen", "أفضل دقة"), accuracyText(session.bestAccuracy))
                    KeyValueRow(tr("Average accuracy", "متوسط الدقة"), accuracyText(session.meanAccuracy))
                    KeyValueRow(tr("Scatter radius", "نصف قطر التشتت"), distanceText(session.spreadM))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (session.running) {
                        OutlinedButton(onClick = onCancel) { Text(tr("Stop", "إيقاف")) }
                    } else {
                        Button(onClick = onStart) { Text(tr("Start 10 samples", "ابدأ 10 قراءات")) }
                    }
                    Button(
                        onClick = { showSave = true },
                        enabled = session.count >= 3
                    ) { Text(tr("Save as place", "حفظ كمكان")) }
                }
            }
            Spacer(Modifier.height(10.dp))
            InfoBanner(
                tr(
                    "Two points a centimetre apart are stored as two separate points with their own names. The question this screen answers is whether your phone can tell them apart right now, and it says so plainly.",
                    "النقطتان اللتان تفصلهما سنتيمترات تُحفظان كنقطتين مستقلتين لكل منهما اسمها. هذه الشاشة تجيب على سؤال واحد: هل يستطيع هاتفك التمييز بينهما الآن، وتقول ذلك بصراحة."
                ),
                color = PointBlue
            )
        }
    }

    if (showSave) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSave = false },
            title = { Text(tr("Name this place", "اسم المكان")) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr("Name", "الاسم")) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(name, session.meanLat, session.meanLon, session.meanAccuracy ?: 0f)
                    showSave = false
                }) { Text(tr("Save", "حفظ")) }
            },
            dismissButton = {
                TextButton(onClick = { showSave = false }) { Text(tr("Cancel", "إلغاء")) }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(
    places: List<SavedLocation>,
    locationState: LocationState,
    onBack: () -> Unit
) {
    var first by remember { mutableStateOf<SavedLocation?>(null) }
    var second by remember { mutableStateOf<SavedLocation?>(null) }
    var menuFor by remember { mutableStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    val position = locationState.displayed

    val lat1 = first?.lat ?: position?.lat
    val lon1 = first?.lon ?: position?.lon
    val lat2 = second?.lat
    val lon2 = second?.lon

    val separation = if (lat1 != null && lon1 != null && lat2 != null && lon2 != null)
        Geo.distanceMeters(lat1, lon1, lat2, lon2) else null

    val accuracy = position?.accuracyM
    val confidence = if (separation != null && accuracy != null) {
        when {
            separation / accuracy >= 2.0 -> SeparationConfidence.HIGH
            separation / accuracy >= 1.0 -> SeparationConfidence.MEDIUM
            separation / accuracy >= 0.5 -> SeparationConfidence.LOW
            else -> SeparationConfidence.UNRELIABLE
        }
    } else SeparationConfidence.UNKNOWN

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Compare nearby points", "مقارنة نقاط قريبة")) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            SectionCard(title = tr("Point 1", "النقطة 1")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { menuFor = 1; menuOpen = true }) {
                        Text(first?.name ?: tr("Point A (live)", "النقطة أ (مباشر)"))
                    }
                    if (first != null) {
                        OutlinedButton(onClick = { first = null }) { Text(tr("Use live A", "استخدم أ")) }
                    }
                }
                Text(
                    if (lat1 != null && lon1 != null) Geo.formatLatLon(lat1, lon1) else "--",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(8.dp))
            SectionCard(title = tr("Point 2", "النقطة 2")) {
                Button(onClick = { menuFor = 2; menuOpen = true }) {
                    Text(second?.name ?: tr("Choose a saved place", "اختر مكاناً محفوظاً"))
                }
                Text(
                    if (lat2 != null && lon2 != null) Geo.formatLatLon(lat2, lon2) else "--",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(Modifier.height(10.dp))
            SectionCard(title = tr("Difference", "الفرق")) {
                KeyValueRow(
                    tr("Straight-line separation", "المسافة بخط مستقيم"),
                    separation?.let { distanceText(it) } ?: "--"
                )
                if (lat1 != null && lon1 != null && lat2 != null && lon2 != null) {
                    val metersPerDegLat = 111132.0
                    val metersPerDegLon = 111132.0 * cos(Math.toRadians((lat1 + lat2) / 2))
                    KeyValueRow(
                        tr("North–south difference", "الفرق شمال–جنوب"),
                        String.format(java.util.Locale.US, "%.2f m", (lat2 - lat1) * metersPerDegLat)
                    )
                    KeyValueRow(
                        tr("East–west difference", "الفرق شرق–غرب"),
                        String.format(java.util.Locale.US, "%.2f m", (lon2 - lon1) * metersPerDegLon)
                    )
                    KeyValueRow(
                        tr("Latitude difference", "فرق خط العرض"),
                        String.format(java.util.Locale.US, "%.7f°", lat2 - lat1),
                        mono = true
                    )
                    KeyValueRow(
                        tr("Longitude difference", "فرق خط الطول"),
                        String.format(java.util.Locale.US, "%.7f°", lon2 - lon1),
                        mono = true
                    )
                }
                KeyValueRow(tr("Current GPS accuracy", "دقة GPS الحالية"), accuracyText(accuracy))
                val verdict = when (confidence) {
                    SeparationConfidence.HIGH -> tr(
                        "Clearly distinguishable at the current accuracy",
                        "يمكن التمييز بينهما بوضوح عند الدقة الحالية"
                    )
                    SeparationConfidence.MEDIUM -> tr(
                        "Probably distinguishable, but close to the accuracy limit",
                        "غالباً يمكن التمييز، لكنها قريبة من حد الدقة"
                    )
                    SeparationConfidence.LOW -> tr(
                        "Marginal: the phone may not tell these two apart right now",
                        "على الحد: قد لا يستطيع الهاتف التمييز بينهما الآن"
                    )
                    SeparationConfidence.UNRELIABLE -> tr(
                        "Not distinguishable at the current accuracy",
                        "لا يمكن التمييز عند الدقة الحالية"
                    )
                    SeparationConfidence.UNKNOWN -> tr("No accuracy reading yet", "لا توجد قراءة دقة بعد")
                }
                Spacer(Modifier.height(6.dp))
                InfoBanner(
                    verdict,
                    color = when (confidence) {
                        SeparationConfidence.HIGH -> PointGreen
                        SeparationConfidence.MEDIUM -> PointBlue
                        SeparationConfidence.LOW -> PointAmber
                        else -> PointRed
                    }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "Both points stay saved as separate places whatever this says. This only tells you whether the GPS fix can separate them.",
                        "يبقى المكانان محفوظين كعنصرين مستقلين أياً كانت النتيجة. هذه القراءة تخبرك فقط هل يمكن لإشارة GPS التمييز بينهما."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                places.take(60).forEach { place ->
                    DropdownMenuItem(
                        text = { Text(place.name) },
                        onClick = {
                            if (menuFor == 1) first = place else second = place
                            menuOpen = false
                        }
                    )
                }
            }
        }
    }
}
