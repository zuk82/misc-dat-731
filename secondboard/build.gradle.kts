plugins { id("com.android.application") }
android {
    namespace = "dev.asu.sandboxsecond"
    compileSdk = 34
    defaultConfig {
        minSdk = 29
        targetSdk = 33
        versionName = "1.0"
        versionCode = 1
    }
}
androidComponents.beforeVariants { if (it.buildType != "debug") it.enable = false }
