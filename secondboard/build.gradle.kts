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
    signingConfigs.getByName("debug") {
        storeFile = file("${rootDir}/debug.keystore")
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
    }
}
androidComponents.beforeVariants { if (it.buildType != "debug") it.enable = false }
