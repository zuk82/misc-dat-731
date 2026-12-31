# Catatan fixture

Probe pertama WO-031 memakai kompiler CLI tanpa nama modul Gradle. P1a berhenti sebelum hasil dengan NoSuchMethodError UserPrefs.providerLimit$app_debug. Tidak ada penyebut perilaku untuk percobaan ini. reprobe.sh memasang -module-name app_debug pada kompilasi salinan instrumentasi, tanpa perubahan input, label, ambang atau pemeriksa. Untuk pemuatan awal b31, classes.jar dibuat dari hasil compileDebugKotlin dan compileDebugJavaWithJavac Gradle, konfigurasi Robolectric relatif sama dan kelas discovery dari direktori kompilasi. Referensi berikut memakai runtime jar Gradle.

Build host memperingatkan platform-tools belum terpasang. Setup R4 memperoleh 403 pada mirror pertama. Maven Central memenuhi hash native, JSON dan empat SDK terinstrumentasi.
