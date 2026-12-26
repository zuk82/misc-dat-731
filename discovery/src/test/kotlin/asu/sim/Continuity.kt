package asu.sim

/** Contract for the local simulation. Only DurableSession.status derives a verified goal. */
enum class Continuity(val message: String) {
    RESUMABLE("Tugas bisa dilanjutkan setelah izin diperiksa."),
    WAITING_APPROVAL("Aku menunggu persetujuanmu."),
    VERIFYING("Aku perlu memeriksa hasilnya terlebih dahulu."),
    DISPATCHED("Tindakan sudah dikirim. Hasilnya masih perlu diperiksa."),
    RESULT_UNKNOWN("Aku belum bisa memastikan hasil tindakan sebelumnya."),
    CANCELLED("Tugas sudah dibatalkan."),
    PARTIAL("Sebagian tugas sudah terverifikasi."),
    PAUSED("Tugas sedang dijeda."),
    BLOCKED("Ada syarat yang belum terpenuhi."),
    ACCESS_CHANGED("Izin aplikasi berubah. Perlu diperiksa kembali."),
    STALE("Data tugas tidak cocok dengan catatan terakhir."),
    UNAVAILABLE("Catatan terakhir belum bisa dibaca."),
    VERIFIED("Tugas selesai dan hasilnya sudah diperiksa.");

    val green get() = this == VERIFIED
}
