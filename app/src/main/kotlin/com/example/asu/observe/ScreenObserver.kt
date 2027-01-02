package com.example.asu.observe

import com.example.asu.policy.Redactor
import java.util.Locale

/**
 * One visible Accessibility node from a single screen observation.
 *
 * Coordinates are absolute screen pixels from getBoundsInScreen(). They are evidence,
 * not guesses: callers should only dispatch a coordinate action when the node is visible,
 * enabled, and clickable (or has a clickable ancestor).
 */
data class UiElementSnapshot(
    val id: String,
    val packageName: String,
    val role: String,
    val className: String,
    val text: String = "",
    val contentDescription: String = "",
    val resourceId: String = "",
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val visible: Boolean = true,
    val clickable: Boolean = false,
    val clickableAncestor: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
    val focusable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val longClickable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val selected: Boolean = false,
    // Local only. Never include source strings or evidence metadata in model output.
    val contentComplete: Boolean = true,
    val progressPercent: Int? = null
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val actionable: Boolean get() = visible && enabled && (clickable || clickableAncestor)
}

/** Normalize Android Accessibility class names without tying the engine to one app. */
internal fun resolveUiElementRole(className: String, editable: Boolean = false): String {
    val simple = className.substringAfterLast('.').lowercase(Locale.ROOT)
    return when {
        editable || simple.contains("edittext") || simple.contains("autocomplete") -> "EDIT_TEXT"
        simple.contains("imagebutton") -> "IMAGE_BUTTON"
        simple.contains("checkbox") -> "CHECKBOX"
        simple.contains("radiobutton") -> "RADIO_BUTTON"
        simple.contains("switch") -> "SWITCH"
        simple.contains("button") -> "BUTTON"
        simple == "progressbar" -> "PROGRESS"
        simple.contains("seekbar") -> "SEEK_BAR"
        simple.contains("spinner") -> "SPINNER"
        simple.contains("recyclerview") || simple.contains("listview") -> "LIST"
        simple.contains("scrollview") -> "SCROLL_CONTAINER"
        simple.contains("imageview") -> "IMAGE"
        simple.contains("text") -> "TEXT"
        else -> "OTHER"
    }
}

/** Escape one value for the compact JSON observation contract. */
private val taggedPackage = Regex("""^\[([^]]+)]\s*""")
private val taggedText = Regex("""^\[([^]]+)]\s*(.*)$""")

private fun jsonQuoted(value: String): String = buildString {
    append('"')
    value.forEach { character ->
        when (character) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> {
                if (character.code < 0x20) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else append(character)
            }
        }
    }
    append('"')
}

/** Ringkasan layar plus peta UI terstruktur dari snapshot Accessibility terbaru. */
data class ScreenDigest(
    val packageName: String,
    val lines: List<String>,
    val elements: List<UiElementSnapshot> = emptyList()
) {
    /**
     * JSON hanya memuat elemen dari package foreground sebagai target aksi.
     * Package lain tetap dicatat sebagai metadata window agar overlay sistem dapat didiagnosis,
     * tetapi label/koordinat window latar tidak boleh dipakai untuk mengetuk.
     */
    fun structuredJson(maxElements: Int = 120, maxChars: Int = 5_500): String {
        val activeElements = elements.asSequence()
            .filter { it.visible && it.packageName.equals(packageName, ignoreCase = true) }
            // Put actionable controls first so a bounded prompt does not hide buttons behind
            // decorative/text-only nodes encountered earlier in the Accessibility tree.
            .sortedWith(
                compareByDescending<UiElementSnapshot> { it.actionable }
                    .thenByDescending { it.editable }
                    .thenByDescending { it.scrollable }
            )
            .take(maxElements.coerceIn(0, 160))
            .toList()
        val otherPackagesJson = lines.mapNotNull { line ->
            taggedPackage.find(line.trim())?.groupValues?.get(1)
        }.filter { it.isNotBlank() && !it.equals(packageName, ignoreCase = true) }
            .distinct()
            .take(12)
            .joinToString(",") { jsonQuoted(it.take(120)) }

        fun encode(element: UiElementSnapshot): String = buildString {
            append("{\"id\":").append(jsonQuoted(element.id))
            append(",\"packageName\":").append(jsonQuoted(element.packageName))
            append(",\"type\":").append(jsonQuoted(element.role))
            append(",\"className\":").append(jsonQuoted(element.className))
            append(",\"text\":").append(jsonQuoted(Redactor.redactLarge(element.text)))
            append(",\"contentDescription\":").append(jsonQuoted(Redactor.redactLarge(element.contentDescription)))
            append(",\"resourceId\":").append(jsonQuoted(element.resourceId))
            append(",\"bounds\":{\"left\":").append(element.left)
            append(",\"top\":").append(element.top)
            append(",\"right\":").append(element.right)
            append(",\"bottom\":").append(element.bottom)
            append(",\"centerX\":").append(element.centerX)
            append(",\"centerY\":").append(element.centerY).append('}')
            append(",\"state\":{\"visible\":").append(element.visible)
            append(",\"enabled\":").append(element.enabled)
            append(",\"clickable\":").append(element.clickable)
            append(",\"clickableAncestor\":").append(element.clickableAncestor)
            append(",\"actionable\":").append(element.actionable)
            append(",\"focused\":").append(element.focused)
            append(",\"focusable\":").append(element.focusable)
            append(",\"editable\":").append(element.editable)
            append(",\"scrollable\":").append(element.scrollable)
            append(",\"longClickable\":").append(element.longClickable)
            append(",\"checkable\":").append(element.checkable)
            append(",\"checked\":").append(element.checked)
            if (element.role == "PROGRESS" && !element.editable) element.progressPercent?.takeIf { it in 0..100 }?.let { append(",\"progressPercent\":").append(it) }
            append(",\"selected\":").append(element.selected)
            append("}}")
        }

        val prefix = "{\"packageName\":" + jsonQuoted(packageName) + ",\"elements\":["
        val suffix = "],\"otherWindowPackages\":[$otherPackagesJson]}"
        val characterLimit = maxChars.coerceIn(512, 12_000)
        return buildString {
            append(prefix)
            var included = 0
            for (element in activeElements) {
                val encoded = encode(element)
                val separatorLength = if (included == 0) 0 else 1
                if (length + separatorLength + encoded.length + suffix.length > characterLimit) break
                if (included > 0) append(',')
                append(encoded)
                included++
            }
            append(suffix)
        }
    }

    fun render(maxChars: Int = 8_000): String {
        // Keep the raw multi-window snapshot local for ScreenGuard. A model should
        // never receive background labels or the contents of an active editor.
        val active = lines.asSequence().map { it.trimStart() }.filter {
            !it.startsWith("[") || it.startsWith("[$packageName]")
        }.take(48).toList()
        if (packageName.isBlank() || ScreenGuard.assess(this).blocked ||
            elements.any { it.visible && it.packageName == packageName && it.editable }) {
            return "Isi layar dibatasi. Periksa layar secara langsung. Tidak ada gambar yang diambil."
        }
        val safeLimit = maxChars.coerceIn(512, 8000)
        val mapJson = structuredJson(maxChars = (safeLimit * 2 / 3).coerceAtLeast(512))
        val progress = ProgressVision.structured(this)?.let { "Indikator $it%. Hasil akhir perlu diverifikasi.\n" }.orEmpty()
        val header = progress + ProgressVision.structureHints(this) + "Aplikasi di depan: " + packageName.ifBlank { "(tidak diketahui)" } + "\n" +
            "PETA_UI_JSON (hanya elemen package foreground yang boleh menjadi target aksi):\n" +
            mapJson + "\nTeks terlihat: "
        val remaining = (safeLimit - header.length).coerceAtLeast(0)
        return Redactor.redactLarge(
            header + active.joinToString(" | ").take(remaining)
        ).take(safeLimit)
    }
}

/**
 * Pemeriksa layar konservatif: hanya menandai kondisi yang PASTI menghalangi aksi UI
 * (dialog izin/pemasang sistem, dialog sistem, perangkat terkunci, aplikasi tidak merespons).
 * Selain itu layar dianggap OK agar aSu tidak gagal palsu.
 */
object ScreenGuard {
    data class Verdict(val blocked: Boolean, val reason: String = "")

    private val BLOCKER_PACKAGES = mapOf(
        "com.google.android.permissioncontroller" to "dialog izin sistem menunggu jawaban",
        "com.android.permissioncontroller" to "dialog izin sistem menunggu jawaban",
        "com.google.android.packageinstaller" to "layar pemasang aplikasi sistem terbuka",
        "com.android.packageinstaller" to "layar pemasang aplikasi sistem terbuka",
        "com.samsung.android.packageinstaller" to "layar pemasang aplikasi Samsung terbuka",
        "android" to "dialog sistem (mis. pilih aplikasi atau aplikasi tidak merespons) terbuka"
    )
    private val LOCK_HINTS = listOf(
        "masukkan pin", "enter pin", "masukkan sandi", "enter password", "gambar pola", "draw pattern",
        "geser untuk membuka", "swipe up to unlock", "sentuh sensor", "touch the fingerprint", "buka kunci", "unlock"
    )
    private val ANR_HINTS = listOf("tidak merespons", "isn't responding", "keeps stopping", "terus berhenti", "has stopped")

    fun assess(digest: ScreenDigest?): Verdict {
        if (digest == null) return Verdict(false)
        val pkg = digest.packageName.lowercase(Locale.ROOT)
        val taggedLines = digest.lines.mapNotNull { line ->
            val match = taggedText.matchEntire(line.trim()) ?: return@mapNotNull null
            match.groupValues[1].lowercase(Locale.ROOT) to match.groupValues[2]
        }
        val visiblePackages = taggedLines.map { it.first }.toSet() + pkg

        // Overlay sistem bisa tampil di atas aplikasi yang tetap menjadi active window.
        BLOCKER_PACKAGES.entries.firstOrNull { it.key in visiblePackages }?.let {
            return Verdict(true, it.value)
        }

        val allVisibleText = buildString {
            append(digest.lines.joinToString(" "))
            append(' ')
            append(taggedLines.joinToString(" ") { it.second })
        }.lowercase(Locale.ROOT)
        val systemUiText = taggedLines.filter { it.first == "com.android.systemui" }
            .joinToString(" ") { it.second }
            .lowercase(Locale.ROOT)
        val lockText = if (systemUiText.isNotBlank()) systemUiText
            else if (pkg == "com.android.systemui") allVisibleText else ""
        if (LOCK_HINTS.any { lockText.contains(it) }) {
            return Verdict(true, "perangkat terkunci")
        }
        if (ANR_HINTS.any { allVisibleText.contains(it) }) {
            return Verdict(true, "aplikasi tidak merespons atau berhenti")
        }
        return Verdict(false)
    }

    /** True only when the requested label is present in the most recent observed text. */
    fun containsVisibleTarget(digest: ScreenDigest, target: String): Boolean {
        val wanted = target.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        if (wanted.isBlank()) return false
        val activePackage = digest.packageName.trim()
        if (activePackage.isBlank()) return false

        // Snapshot dapat memuat beberapa window sekaligus. Label dari app di belakang
        // overlay tidak boleh menjadi bukti target ada pada window aktif.
        return digest.lines.any { line ->
            val match = taggedPackage.find(line.trim()) ?: return@any false
            if (!match.groupValues[1].equals(activePackage, ignoreCase = true)) return@any false
            val visible = line.trim().substring(match.range.last + 1)
                .lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ").trim()
            if (wanted.all { it.isDigit() }) {
                Regex("""(?:^|\D)""" + Regex.escape(wanted) + """(?:\D|$)""").containsMatchIn(visible)
            } else visible.contains(wanted)
        }
    }

}


/** Detects expanded Quick Settings only when SystemUI, brightness and multiple tiles are visible. */
object SystemUiQuickSettingsPolicy {
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    fun isExpandedQuickSettings(digest: ScreenDigest?): Boolean {
        if (digest == null || !digest.packageName.equals(SYSTEM_UI_PACKAGE, ignoreCase = true)) return false
        val visibleText = digest.lines.joinToString(" ") { line ->
            val tagged = taggedText.matchEntire(line.trim())
            if (tagged != null && tagged.groupValues[1].equals(SYSTEM_UI_PACKAGE, ignoreCase = true)) {
                tagged.groupValues[2]
            } else line
        }.lowercase(Locale.ROOT)

        val hasBrightnessPanel = listOf(
            "brightness settings panel", "display brightness", "pengaturan kecerahan", "kecerahan layar"
        ).any { visibleText.contains(it) }
        if (!hasBrightnessPanel) return false

        val tileGroups = listOf(
            listOf("bluetooth"),
            listOf("wi-fi", "wifi"),
            listOf("mobile data", "mobile,data", "data seluler"),
            listOf("location", "lokasi"),
            listOf("power off", "matikan perangkat"),
            listOf("devices", "perangkat"),
            listOf("airplane mode", "mode pesawat")
        )
        return tileGroups.count { group -> group.any { visibleText.contains(it) } } >= 3
    }
}
