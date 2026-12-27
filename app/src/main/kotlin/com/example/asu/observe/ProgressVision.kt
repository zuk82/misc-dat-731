package com.example.asu.observe

import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Advisory only. A cropped bar supplied by the user can never
 * satisfy a planner postcondition, authorize dispatch or generate a D claim.
 */
internal object ProgressVision {
    const val LIMIT = 2 * 1024 * 1024

    fun percent(min: Float, max: Float, value: Float): Int? {
        if (!min.isFinite() || !max.isFinite() || !value.isFinite() ||
            !(max - min).isFinite() || max <= min || value !in min..max) return null
        return ((value - min) / (max - min) * 100).roundToInt()
    }

    /** Surface conflicts to the planner without copying labels or inferring completion. */
    fun structureHints(screen: ScreenDigest): String {
        val nodes = screen.elements.filter { it.visible }
        if (nodes.isEmpty() || screen.packageName.isBlank() || ScreenGuard.assess(screen).blocked ||
            nodes.any { it.editable }) return ""
        if (nodes.any { it.packageName != screen.packageName })
            return "Beberapa jendela terlihat. Periksa ulang fokus aplikasi.\n"
        val controls = nodes.filter { it.actionable && it.contentComplete && it.right > it.left && it.bottom > it.top }
        val repeated = controls.groupBy { it.text.ifBlank { it.contentDescription }.trim().lowercase() }
            .any { (label, group) -> label.isNotEmpty() && group.map { it.id }.distinct().size > 1 }
        // Independent accessible controls sharing a hit point can make a
        // coordinate fallback ambiguous. Limit comparisons on large lists.
        val hits = controls.asSequence().filter { it.clickable }.take(48).toList()
        val overlap = hits.indices.any { i ->
            val a = hits[i]
            (0 until i).any { j ->
                val b = hits[j]
                a.id != b.id && a.centerX in b.left until b.right && a.centerY in b.top until b.bottom &&
                    b.centerX in a.left until a.right && b.centerY in a.top until a.bottom
            }
        }
        return buildString {
            if (overlap) appendLine("Area sentuh bertumpuk. Periksa ulang struktur dan identitas kontrol sebelum bertindak.")
            if (nodes.any { it.role == "PROGRESS" && it.progressPercent == 100 })
                appendLine("Indikator penuh belum membuktikan hasil. Periksa perubahan di tujuan.")
            if (nodes.count { it.role == "PROGRESS" } > 1) appendLine("Beberapa indikator aktif. Pilih sasaran.")
            if (repeated) appendLine("Label kontrol berulang. Pastikan ID dan posisi sebelum memilih.")
            if (controls.any { it.checkable }) {
                val checks = controls.filter { it.checkable }
                appendLine("Kontrol pilihan aktif yang ditandai ${checks.count { it.checked }} dari ${checks.size}.")
            }
            if (nodes.any { it.clickable && !it.enabled }) appendLine("Ada kontrol nonaktif. Periksa prasyarat.")
        }
    }

    fun structured(screen: ScreenDigest): Int? {
        if (screen.packageName.isBlank() || ScreenGuard.assess(screen).blocked ||
            screen.elements.any { it.visible && (it.editable || it.packageName != screen.packageName) }) return null
        return screen.elements.singleOrNull { it.visible && it.role == "PROGRESS" }
            ?.progressPercent?.takeIf { it in 0..100 }
    }

    /** Optional pixel source belongs to this observation only. Never combine a previous screen and a new image. */
    fun inspect(screen: ScreenDigest?, ageMs: Long, permitted: Boolean, image: (() -> InputStream?)?): String {
        if (!permitted || ageMs !in 0L..120_000L) return "Izin atau sesi pemeriksaan berakhir."
        if (screen != null) {
            if (ageMs > 1500 || screen.packageName.isBlank() || ScreenGuard.assess(screen).blocked ||
                screen.elements.any { it.visible && (it.editable || it.packageName != screen.packageName) })
                return "Layar berubah atau dibatasi. Periksa langsung."
            if (screen.elements.count { it.visible && it.role == "PROGRESS" } > 1)
                return "Ada beberapa indikator. Pilih satu sebelum memperkirakan kemajuan."
            structured(screen)?.let { return "Indikator Android $it%. Periksa hasil akhir secara terpisah." }
        }
        val start = SystemClock.elapsedRealtime()
        val guess = image?.invoke()?.use { decode(it) }
            ?: return "Indikator tidak jelas. Pilih potongan rapat satu batang horizontal atau vertikal."
        if (ageMs + (SystemClock.elapsedRealtime() - start) > (if (screen == null) 120000L else 1500L))
            return "Pemeriksaan terlalu lama. Periksa lagi."
        val sides = if (guess.vertical) "bawah" to "atas" else "kiri" to "kanan"
        return "Perkiraan visual sekitar ${guess.percent}% jika terisi dari ${sides.first}, " +
            "${100 - guess.percent}% dari ${sides.second}. Gambar bisa sudah lama. Periksa hasil di aplikasi sebelum mengulang tindakan."
    }

    private data class Estimate(val percent: Int, val vertical: Boolean)

    private fun decode(input: InputStream): Estimate? {
        val started = SystemClock.elapsedRealtime()
        val bytes = ByteArray(LIMIT + 1)
        try {
            var n = 0
            while (n <= LIMIT) {
                if (SystemClock.elapsedRealtime() - started > 2000) return null
                val count = input.read(bytes, n, minOf(16384, bytes.size - n))
                if (count == -1) break
                if (count <= 0) return null
                n += count
            }
            if (n !in 1..LIMIT) return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, n, opts)
            if (opts.outMimeType !in setOf("image/png", "image/jpeg", "image/webp") ||
                maxOf(opts.outWidth,opts.outHeight) !in 48..4096 || minOf(opts.outWidth,opts.outHeight) !in 5..512) return null
            val vertical = opts.outHeight > opts.outWidth
            val length = maxOf(opts.outWidth,opts.outHeight)
            if (length < minOf(opts.outWidth,opts.outHeight) * 4) return null
            opts.inJustDecodeBounds = false
            while (length / opts.inSampleSize.coerceAtLeast(1) > 512) {
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, n, opts) ?: return null
            return try {
                if (SystemClock.elapsedRealtime() - started > 2000 || maxOf(bitmap.width,bitmap.height) > 513) return null
                val cut = if (vertical) infer(bitmap.height, bitmap.width) { x,y -> bitmap.getPixel(y, bitmap.height - 1 - x) }
                    else infer(bitmap.width, bitmap.height, bitmap::getPixel)
                cut?.let { Estimate(it, vertical) }
            } finally { bitmap.recycle() }
        } finally { bytes.fill(0) }
    }

    /** Require a high-contrast, monotone two-region boundary across five independent scan lines. */
    fun infer(width: Int, height: Int, pixel: (Int, Int) -> Int): Int? {
        if (width !in 48..513 || height !in 5..128 || width < height * 4) return null
        fun delta(a: Int, b: Int) = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)),
            abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255)))
        val cuts = IntArray(5)
        for (i in cuts.indices) {
            val y = (height - 1) * i / 4
            val left = pixel(width / 20, y)
            val right = pixel(width - 1 - width / 20, y)
            if (delta(left, right) < 70) return null
            var cut = -1
            var fuzzy = 0
            for (x in 0 until width) {
                val c = pixel(x, y)
                if (c ushr 24 < 240) return null
                when {
                    delta(c, left) <= 30 -> if (cut >= 0) return null
                    delta(c, right) <= 30 -> if (cut < 0) cut = x
                    ++fuzzy > maxOf(2, width / 50) -> return null
                }
            }
            if (cut <= 0) return null
            cuts[i] = cut
        }
        cuts.sort()
        if (cuts.last() - cuts.first() > maxOf(2, width / 40)) return null
        return (cuts[2] * 100.0 / width).roundToInt()
    }
}
