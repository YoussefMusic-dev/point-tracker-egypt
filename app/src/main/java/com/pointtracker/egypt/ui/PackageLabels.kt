package com.pointtracker.egypt.ui

import androidx.compose.runtime.Composable
import com.pointtracker.egypt.data.db.LocationCategory

/**
 * Arabic names for the map packages. The catalogue is data and stays in one language; this is a
 * display layer so an Arabic interface never shows "Cairo" inside an Arabic sentence.
 */
private val arabicPackageNames = mapOf(
    "egypt" to "مصر (كلها)",
    "greater-cairo" to "القاهرة الكبرى",
    "cairo-city" to "القاهرة",
    "giza" to "الجيزة",
    "new-cairo" to "القاهرة الجديدة",
    "sixth-of-october" to "السادس من أكتوبر",
    "new-capital" to "العاصمة الإدارية",
    "maadi-helwan" to "المعادي وحلوان",
    "alexandria" to "الإسكندرية",
    "north-coast" to "الساحل الشمالي",
    "delta" to "الدلتا",
    "canal-sinai" to "قناة السويس وسيناء",
    "sharm-dahab" to "شرم الشيخ ودهب",
    "hurghada-redsea" to "الغردقة والبحر الأحمر",
    "upper-egypt" to "الصعيد",
    "luxor" to "الأقصر",
    "aswan" to "أسوان",
    "assiut" to "أسيوط",
    "fayoum" to "الفيوم",
    "mansoura" to "المنصورة",
    "tanta" to "طنطا",
    "port-said" to "بورسعيد",
    "ismailia" to "الإسماعيلية",
    "suez" to "السويس",
    "western-desert" to "الصحراء الغربية"
)

/** The package name to show: Arabic when the interface is Arabic, otherwise the catalogue name. */
@Composable
fun packageLabel(id: String, fallback: String): String =
    if (LocalArabic.current) arabicPackageNames[id] ?: fallback else fallback

/** The package kind as a word in the current language. */
@Composable
fun kindLabel(kind: String): String = when (kind) {
    "country" -> tr("whole country", "البلد كله")
    "city" -> tr("city", "مدينة")
    "region" -> tr("region", "منطقة")
    else -> kind
}

private val arabicCategoryNames = mapOf(
    "cat-gate" to "بوابة",
    "cat-building" to "مبنى",
    "cat-entrance" to "مدخل",
    "cat-parking" to "جراج",
    "cat-shop" to "متجر",
    "cat-food" to "أكل",
    "cat-facility" to "مرفق",
    "cat-meeting" to "نقطة لقاء",
    "cat-other" to "أخرى"
)

/** The category name to show, in the language of the interface. */
@Composable
fun categoryLabel(category: LocationCategory): String =
    if (LocalArabic.current) arabicCategoryNames[category.id] ?: category.name else category.name
