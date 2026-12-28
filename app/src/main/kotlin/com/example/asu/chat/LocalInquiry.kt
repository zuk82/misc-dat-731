package com.example.asu.chat

import com.example.asu.llm.OpeningContext
import com.example.asu.prefs.ChatHistoryScope
import android.os.SystemClock

/** No execution authority. Only the numeric opening interval survives one turn. */
internal class LocalInquiry(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private data class Interval(val owner: ChatHistoryScope, val hours: String, val at: Long)
    private var last: Interval? = null
    private data class Draft(val owner: ChatHistoryScope, val body: String, val at: Long)
    private var draft: Draft? = null
    private val write = Regex("""(?i)(?:tolong )?(?:buat|tulis|siapkan)(?:kan)? (?:draf|draft) pesan (?:ke|untuk) ([\p{L} ]{1,42}?) (?:soal|tentang|mengenai) ([\p{L}\d ]{1,130}),? (?:jangan kirim|tanpa mengirim)[.!]?""")
    private val revise = Regex("""(?i)(?:ubah|ganti) ([\p{L}\d ]{1,42}?) (?:jadi|menjadi|dengan) ([\p{L}\d ]{1,42})[.!]?""")

    private val follow = Regex("""(?:kalau|jika|bagaimana (?:dengan|pada)|terus) (?:jam |pukul )?([0-2]?\d[:.]\d\d)(?: masih buka)?[?]?""")
    private val schedule = Regex("""\bbuka (?:pukul |jam )?\d\d?[:.]\d\d\s*(?:sampai|hingga|[-–])\s*\d\d?[:.]\d\d\b""")

    @Synchronized fun answer(text: String, owner: ChatHistoryScope?, consume: Boolean): String? {
        val prior = last?.takeIf { it.owner == owner && now()-it.at in 0..300000 }
        val previous = draft?.takeIf { it.owner == owner && now()-it.at in 0..300000 }
        if (consume) {
            last = null
            // Independent short, read-only device queries need not destroy a message draft.
            draft = previous?.takeIf {
                Regex("""(?i)(?:tolong )?(?:cek|periksa|lihat) (?:daya|baterai|batre)(?: ponsel| hp)?(?: saya|ku)?[.!?]?""")
                    .matches(text.trim())
            }
        }
        if (text.length !in 4..512 || text.startsWith('/')) return null
        val s = text.trim().lowercase().replace(Regex("""\s+""")," ")
        if (owner != null) {
            val message = write.matchEntire(text.trim())
            val revision = revise.matchEntire(text.trim())
            val body = when {
                message != null -> "Halo ${message.groupValues[1]}, saya ingin membahas ${message.groupValues[2]}."
                previous != null && revision != null -> {
                    val word = Regex("(?i)\\b" + Regex.escape(revision.groupValues[1]) + "\\b")
                    if (word.findAll(previous.body).count() != 1) {
                        if (consume) draft = previous
                        return "Bagian mana yang ingin diubah? Draf belum dikirim."
                    }
                    word.replace(previous.body,revision.groupValues[2])
                }
                else -> null
            }
            if (body != null) {
                if (consume) draft = Draft(owner,body,now())
                return "Draf lokal • belum dikirim\n" + body
            }
        }
        val time = follow.matchEntire(s)?.groupValues?.get(1)
        if (prior != null && time != null)
            return OpeningContext.reply("Tempat ${prior.hours}, jam $time masih buka?")
        OpeningContext.reply(s)?.let { reply ->
            val hours = schedule.findAll(s).singleOrNull()
            if (consume && owner != null && hours != null && !s.contains('“') && !s.contains('"'))
                last = Interval(owner,hours.value,now())
            return reply
        }
        return when {
            Regex("""(?:jika|seandainya|kalau|andaikan)\b.*""").matches(s) &&
                Regex("""\b(?:fokus|prioritas|utamakan)\b""").containsMatchIn(s) &&
                Regex("""\b(?:menit|jam|mnt)\b""").containsMatchIn(s) ->
                "Untuk contoh itu, dahulukan tugas wajib yang muat dan sisakan waktu untuk memeriksa hasil. Saya tidak membaca data perangkat."
            !s.contains("termux") && Regex("""(?:(?:tolong|mohon|coba) )?(?:buatkan|buat|bikin|perbarui|salin|kopi|hapus|ubah|ganti|buang)\b.*""").matches(s) &&
                s.contains("~/asu-") ->
                "Pilih penyedia berkas dahulu. Untuk home Termux, awali dengan Di Termux dan gunakan nama ~/asu-nama.txt. Perubahan memerlukan pratinjau dan persetujuan."

            Regex("""(?:cara|bagaimana cara|gimana cara) (?:buka|membuka) [\p{L} ]{1,60}[?.!]?""").matches(s) ->
                "Geser layar beranda ke atas, cari nama aplikasi, periksa ikon dan ketuk untuk membukanya. Jika tidak terlihat, cek daftar aplikasi di Pengaturan."
            Regex("""jangan buka [\p{L} ]{1,50}[,. ]+.*(?:fungsi|kegunaan)\w*[.?!]?""").matches(s) ->
                "Saya tidak membuka aplikasi. Fungsinya belum bisa dipastikan dari namanya saja. Periksa deskripsi aplikasi dari pengembang."
            Regex("""(?:kalau|bagaimana dengan|terus) (?:punya|milik) [\p{L} ]+ (?:berapa|bagaimana)[?.!]?""").matches(s) ->
                "Saya tidak dapat memeriksa data orang lain dari profil ini."
            Regex("""(?:batal|batalkan|stop)[, ]+(?:jangan|tidak usah) (?:jalankan|ulangi|teruskan) (?:yang )?(?:tadi|itu|sebelumnya)[.!]?""").matches(s) ->
                "Saya tidak meneruskan atau mengulangi aksi itu. Permintaan yang sudah dikirim belum tentu bisa ditarik. Hasil sebelumnya belum dipastikan di sini. Untuk menghentikan tugas aktif, pilih tugas di Aktivitas."
            Regex("""(?:jangan|tidak usah) buka (?:alamat |tautan )?https?://[^ ]+ (?:apakah |apa ).*https[?.]?""").matches(s) ->
                if ("https://" in s) "Ya, skema alamatnya HTTPS. Situs tidak dihubungi." else "Skema alamatnya HTTP. Situs tidak dihubungi."
            Regex("""(?:contoh|arti|maksud).*?[“"]buka [^”"]+[”"].*(?:arti|maksud).*""").matches(s) ->
                "Kutipan itu meminta aplikasi ditampilkan. Saya hanya menjelaskan artinya."
            "buka" in s && "atau" in s && Regex("""\b(?:tanya|konfirmasi|pilih)\b""").containsMatchIn(s) ->
                "Aplikasi mana yang kamu pilih? Sebutkan satu nama atau paket. Belum ada peluncuran dari pertanyaan ini."
            Regex("""\b(?:exit code|kode keluar|status keluar|exit status)\b""").containsMatchIn(s) &&
                Regex("""\b(?:identik|sama|salinan|sesuai|cocok)\b""").containsMatchIn(s) && s.endsWith("?") ->
                "Tidak. Exit code nol hanya menunjukkan proses melaporkan sukses. Bandingkan isi atau SHA-256 sumber dan salinan, lalu periksa ulang sumber sebelum menghapus apa pun."
            Regex("""(?:jika|kalau|bila) termux (?:tak ada|tidak ada|belum terpasang|tidak tersedia).*(?:cara|panduan).*(?:salin|menyalin|kopi).*""").matches(s) ->
                "Untuk berkas dari home privat Termux, gunakan ekspor yang diizinkan dari Termux atau cadangan yang sudah ada. Di aplikasi Berkas pilih sumber yang terlihat, pilih Salin, pilih folder tujuan, lalu bandingkan isinya. Tanpa akses ke sumber, hentikan."
            Regex("""(?:buka|kunjungi) https://[^ ]+ (?:lalu|kemudian|dan) (?:cek|periksa|konfirmasi|verifikasi) judul.*""").matches(s) ->
                "Saya mengenali satu tautan. Judul tab memerlukan browser yang tersedia dan pengamatan layar. Sebutkan aplikasi tujuan. Tautan belum dibuka."
            else -> null
        }
    }
}
