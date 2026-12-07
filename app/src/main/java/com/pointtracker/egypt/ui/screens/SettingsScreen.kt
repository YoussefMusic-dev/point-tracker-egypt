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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pointtracker.egypt.data.db.UserSettings
import com.pointtracker.egypt.ui.components.ConfirmDialog
import com.pointtracker.egypt.ui.components.InfoBanner
import com.pointtracker.egypt.ui.components.KeyValueRow
import com.pointtracker.egypt.ui.components.SectionCard
import com.pointtracker.egypt.ui.theme.PointAmber
import com.pointtracker.egypt.ui.theme.PointBlue
import com.pointtracker.egypt.ui.theme.PointRed
import com.pointtracker.egypt.ui.tr
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    placesCount: Int,
    historyCount: Int,
    gpsFixCount: Int,
    installedPackages: Int,
    onSave: (UserSettings) -> Unit,
    onExportGpx: () -> Unit,
    onExportKml: () -> Unit,
    onExportGeoJson: () -> Unit,
    onExportCsv: () -> Unit,
    onImport: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onDeleteAll: () -> Unit,
    onOpenPermissionHelp: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    var current by remember(settings) { mutableStateOf(settings) }
    var showDeleteAll by remember { mutableStateOf(false) }

    fun update(block: (UserSettings) -> UserSettings) {
        current = block(current)
        onSave(current)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Settings", "الإعدادات")) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = tr("Back", "رجوع"))
                        }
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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionCard(title = tr("Language and appearance", "اللغة والمظهر")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { update { it.copy(language = "en") } },
                        label = { Text(if (current.language == "en") "✓ English" else "English") }
                    )
                    AssistChip(
                        onClick = { update { it.copy(language = "ar") } },
                        label = { Text(if (current.language == "ar") "✓ العربية" else "العربية") }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { update { it.copy(darkTheme = false, followSystemTheme = false) } },
                        label = { Text(if (!current.darkTheme && !current.followSystemTheme) "✓ " + tr("Light", "فاتح") else tr("Light", "فاتح")) }
                    )
                    AssistChip(
                        onClick = { update { it.copy(darkTheme = true, followSystemTheme = false) } },
                        label = { Text(if (current.darkTheme && !current.followSystemTheme) "✓ " + tr("Dark", "داكن") else tr("Dark", "داكن")) }
                    )
                    AssistChip(
                        onClick = { update { it.copy(followSystemTheme = true) } },
                        label = { Text(if (current.followSystemTheme) "✓ " + tr("System", "النظام") else tr("System", "النظام")) }
                    )
                }
            }

            SectionCard(title = tr("Location and tracking", "الموقع والتتبع")) {
                Text(
                    tr("Update interval", "معدل التحديث") + ": " + "${current.updateIntervalMs / 1000} s",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = current.updateIntervalMs.toFloat(),
                    onValueChange = { update { s -> s.copy(updateIntervalMs = it.roundToInt().toLong()) } },
                    valueRange = 1000f..10000f,
                    steps = 8
                )
                Text(
                    tr("Faster updates give a smoother track and cost battery. One second is the fastest a phone normally provides.", "التحديث الأسرع يعطي مساراً أنعم لكنه يستهلك البطارية. ثانية واحدة هي أسرع ما يقدمه الهاتف عادة."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("Arrival radius", "نصف قطر الوصول") + ": " + "${current.arrivalRadiusM.roundToInt()} m",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = current.arrivalRadiusM.toFloat(),
                    onValueChange = { update { s -> s.copy(arrivalRadiusM = it.toDouble()) } },
                    valueRange = 5f..100f
                )
                Text(
                    tr("Set this to at least your usual GPS accuracy, otherwise arrival fires too early.", "اجعلها على الأقل بقدر دقة GPS المعتادة، وإلا سيصل التنبيه مبكراً."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                SwitchRow(tr("Precision mode (keep the GPS at maximum accuracy)", "وضع الدقة (أقصى دقة لنظام GPS)"), current.precisionMode) {
                    update { s -> s.copy(precisionMode = it) }
                }
                SwitchRow(tr("Show accuracy circle on the map", "إظهار دائرة الدقة على الخريطة"), current.showAccuracyCircle) {
                    update { s -> s.copy(showAccuracyCircle = it) }
                }
                SwitchRow(tr("Keep the screen on while navigating", "إبقاء الشاشة مضاءة أثناء التوجيه"), current.keepScreenOn) {
                    update { s -> s.copy(keepScreenOn = it) }
                }
                Text(
                    tr("Jump filter speed", "تصفية قفزات GPS") + ": " + String.format(java.util.Locale.US, "%.1f m/s", current.maxSpeedFilterMps),
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = current.maxSpeedFilterMps.toFloat(),
                    onValueChange = { update { s -> s.copy(maxSpeedFilterMps = it.toDouble()) } },
                    valueRange = 2f..15f
                )
                Text(
                    tr("Fixes implying a faster movement than this are rejected as GPS jumps and recorded as rejected, not smoothed into the track.", "القراءات التي تعني حركة أسرع من ذلك تُرفض كقفزات GPS وتُسجل كمرفوضة، ولا تُدمج في المسار."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SectionCard(title = tr("Alerts and voice", "التنبيهات والصوت")) {
                SwitchRow(tr("Voice guidance (off by default)", "التوجيه الصوتي (مغلق افتراضياً)"), current.voiceGuidance) {
                    update { s -> s.copy(voiceGuidance = it) }
                }
                SwitchRow(tr("Vibration", "اهتزاز"), current.vibration) {
                    update { s -> s.copy(vibration = it) }
                }
                SwitchRow(tr("Proximity alert to Point B", "تنبيه القرب من النقطة ب"), current.proximityAlerts) {
                    update { s -> s.copy(proximityAlerts = it) }
                }
                if (current.proximityAlerts) {
                    Text(
                        tr("Alert distance", "مسافة التنبيه") + ": ${current.proximityAlertDistanceM.roundToInt()} m",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = current.proximityAlertDistanceM.toFloat(),
                        onValueChange = { update { s -> s.copy(proximityAlertDistanceM = it.toDouble()) } },
                        valueRange = 20f..500f
                    )
                }
            }

            SectionCard(title = tr("Data", "البيانات")) {
                KeyValueRow(tr("Saved places", "الأماكن المحفوظة"), placesCount.toString())
                KeyValueRow(tr("Recorded walks", "المشاوير المسجلة"), historyCount.toString())
                KeyValueRow(tr("GPS fixes stored", "قراءات GPS المخزنة"), gpsFixCount.toString())
                KeyValueRow(tr("Offline packages", "حزم الخرائط"), installedPackages.toString())
                Spacer(Modifier.height(8.dp))
                Text(tr("Export saved places", "تصدير الأماكن"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onExportGpx) { Text("GPX") }
                    OutlinedButton(onClick = onExportKml) { Text("KML") }
                    OutlinedButton(onClick = onExportGeoJson) { Text("GeoJSON") }
                    OutlinedButton(onClick = onExportCsv) { Text("CSV") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = onImport) { Text(tr("Import file", "استيراد ملف")) }
                    OutlinedButton(onClick = onBackup) { Text(tr("Backup", "نسخة احتياطية")) }
                    OutlinedButton(onClick = onRestore) { Text(tr("Restore", "استعادة")) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showDeleteAll = true },
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = PointRed)
                ) { Text(tr("Delete all local data", "حذف كل البيانات المحلية")) }
            }

            SectionCard(title = tr("Permissions and privacy", "الأذونات والخصوصية")) {
                InfoBanner(
                    tr(
                        "The app needs precise location permission to work. Without it there is no Point A and no navigation. Nothing is uploaded: no account, no cloud, no trackers, no advertising.",
                        "التطبيق يحتاج إذن الموقع الدقيق ليعمل. بدونه لا توجد نقطة أ ولا توجيه. لا يتم رفع أي شيء: لا حساب ولا سحابة ولا إعلانات."
                    ),
                    color = PointBlue
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenPermissionHelp) {
                    Text(tr("How to grant location permission", "كيف تمنح إذن الموقع"))
                }
            }

            SectionCard(title = tr("What this app can and cannot do", "ما يستطيعه التطبيق وما لا يستطيعه")) {
                InfoBanner(
                    tr(
                        "GPS on a phone is accurate to roughly 3–8 m in open sky and much worse next to buildings, walls or indoors. This app never claims centimetre or guaranteed 5 m accuracy. What it does guarantee is that two saved points are two points: separate records, separate names, coordinates stored unrounded, nothing merged, nothing hidden.",
                        "دقة GPS في الهاتف تتراوح عادة بين 3 و8 أمتار في العراء، وتضعف كثيراً بجانب المباني أو داخلها. التطبيق لا يدعي دقة سنتيمترية أو 5 أمتار مضمونة. ما يضمنه هو أن النقطتين تبقى نقطتين: سجلان منفصلان واسمان وإحداثيات غير مقربة، بلا دمج أو إخفاء."
                    ),
                    color = PointAmber
                )
                Spacer(Modifier.height(8.dp))
                InfoBanner(
                    tr(
                        "Offline routing uses OpenStreetMap footpaths plus any paths you draw yourself. Where OpenStreetMap has no footpath inside a compound, the app says so and asks you to draw one instead of inventing a route.",
                        "التوجيه بدون إنترنت يستخدم مسارات المشي في OpenStreetMap بالإضافة إلى المسارات التي ترسمها. حيث لا توجد مسارات في OpenStreetMap داخل المجموعة، يقول التطبيق ذلك ويطلب منك رسمها بدل اختراع مسار."
                    ),
                    color = PointAmber
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "Map data © OpenStreetMap contributors, ODbL 1.0. Point Tracker Egypt version " + com.pointtracker.egypt.BuildConfig.VERSION_NAME,
                        "بيانات الخريطة © مساهمو OpenStreetMap، رخصة " + com.pointtracker.egypt.ui.ltr("ODbL 1.0.") + " متتبع النقاط مصر إصدار " + com.pointtracker.egypt.ui.ltr(com.pointtracker.egypt.BuildConfig.VERSION_NAME)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    if (showDeleteAll) {
        ConfirmDialog(
            title = tr("Delete all local data?", "حذف كل البيانات المحلية؟"),
            text = tr(
                "Saved places, compound paths, walks and GPS history on this phone will be deleted. Downloaded map packages are not touched. This cannot be undone.",
                "سيتم حذف الأماكن المحفوظة ومسارات المجموعات والمشاوير وسجل GPS من هذا الهاتف. لن تُحذف حزم الخرائط المحملة. لا يمكن التراجع."
            ),
            onConfirm = {
                onDeleteAll()
                showDeleteAll = false
            },
            onDismiss = { showDeleteAll = false }
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
