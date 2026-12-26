# APK lokal varian debug

Waktu modifikasi APK adalah waktu hasil build lokal. Identitas diambil memakai aapt dump badging dan apksigner verify --verbose. Tidak ada publikasi APK.

```text
1aeb1969ba41f794be51b539c0e5ad24b1360ea9
app/build/outputs/apk/debug/app-debug.apk 31629564 2026-12-27 02:05:28.821152172 +0700
4720a44cc8563a4df4a1e8683d5c5370e99fbae2c2138bef766cfb10867f5873  app/build/outputs/apk/debug/app-debug.apk
package: name='com.example.asu.qxpdjj' versionCode='2' versionName='0.2' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
sdkVersion:'29'
targetSdkVersion:'33'
application-debuggable
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): false
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1
```
