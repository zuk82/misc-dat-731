package com.example.asu.observe

/**
 * Package pemutar musik yang benar-benar di-resolve untuk satu tugas.
 *
 * Verifikasi MediaSession harus membandingkan bukti dengan pemutar TARGET, bukan
 * dengan satu aplikasi yang di-hardcode. Package target di sini berasal dari hasil
 * eksekusi langkah openApp pemutar (ActionResult.packageName), sehingga pengguna yang
 * memilih Spotify diverifikasi terhadap Spotify dan Musicolet tetap bekerja.
 *
 * Nilai pertama yang tidak kosong menang agar resume/replan tidak mengubah target di
 * tengah jalan. Hanya di RAM; hilang saat proses berakhir (pemanggil harus gagal-tertutup
 * bila tidak ada package yang dapat dipastikan).
 */
object MusicPlaybackTargetStore {
    const val MAX_ENTRIES = 32

    private val lock = Any()
    private val packages = LinkedHashMap<String, String>()

    internal fun record(taskId: String, packageName: String) {
        if (taskId.isBlank()) return
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return
        synchronized(lock) {
            if (packages.containsKey(taskId)) return
            packages[taskId] = pkg
            while (packages.size > MAX_ENTRIES) {
                val oldest = packages.keys.firstOrNull() ?: break
                packages.remove(oldest)
            }
        }
    }

    internal fun get(taskId: String): String? = synchronized(lock) { packages[taskId] }

    internal fun clear(taskId: String) {
        synchronized(lock) { packages.remove(taskId) }
    }

    internal fun clearForTest() {
        synchronized(lock) { packages.clear() }
    }
}
