# Lingkungan uji

Checkout bersih di /workspace/misc-dat-731. Linux dengan 4 CPU dan batas RAM 16 GiB, disk kosong awal 30 GiB. JDK sistem 21, build memakai Temurin 17.0.19. Gradle wrapper 8.7, Kotlin 1.9.24, AGP 8.5.2, KSP 1.9.24-1.0.20, Room 2.6.1, JUnit 4.13.2, Robolectric 4.14.1 API 33. Android SDK platform android-34 dan android-34-ext12, build-tools 34.0.0. Tidak ada adb, emulator, /dev/kvm atau perangkat terhubung yang teridentifikasi. Lisensi tambahan platform-tools tidak diterima oleh executor.

## Reproduksi

Gunakan checkout bersih dengan debug.keystore lokal sesuai android-build.yml. Jangan commit kunci. Tetapkan JAVA_HOME, GRADLE_USER_HOME, ANDROID_HOME dan ANDROID_USER_HOME pada lokasi yang sesuai. Di Cloud, arahkan user.home JVM ke /workspace. Cache Gradle awal kurang lint-gradle 31.5.2 dan org.json 20240303. Resolusi memakai proxy bawaan Cloud dan salinan truststore JDK dengan sertifikat Cloud. Mirror Google Maven Central mengembalikan 403 di Cloud. JAR/POM android-all-instrumented 13-robolectric-9030017-i7, 14-robolectric-10818077-i7 dan 15-robolectric-12650502-i7 diambil dari repo.maven.apache.org ke cache Maven lokal dan diverifikasi SHA-256. Tidak ada perubahan repository dependency.

```sh
export JAVA_HOME=/workspace/temurin-17.0.19 GRADLE_USER_HOME=/workspace/.gradle
export ANDROID_HOME=/workspace/android-sdk ANDROID_USER_HOME=/workspace/.android
export JAVA_TOOL_OPTIONS=-Duser.home=/workspace
./gradlew --no-daemon --max-workers=3 -Dorg.gradle.jvmargs=-Xmx4g -Pkotlin.compiler.execution.strategy=in-process --continue --offline clean :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Gunakan --offline setelah dependensi tersedia. Parameter proxy spesifik lingkungan tidak disertakan. Waktu pada log dan metadata file mengikuti jam lingkungan masing-masing.
