plugins {
    id("com.android.library") version "8.5.2" apply false
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    id("com.google.devtools.ksp") version "1.9.24-1.0.20" apply false
    id("com.google.android.libraries.mapsplatform.secrets-gradle-plugin") version "2.0.1" apply false
}

// Optional owner-managed, debug-only identity shared by the app and disposable fixtures.
// Never send these values as command-line options. No key is generated or exported here.
subprojects {
    pluginManager.withPlugin("com.android.application") {
        val external = providers.environmentVariable("ASU_DEBUG_KEYSTORE").orNull
        fun required(name: String) = providers.environmentVariable(name).orNull
            ?.takeIf { it.isNotBlank() } ?: error("Missing debug signing variable $name")
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            signingConfigs.getByName("debug") {
                if (external == null) {
                    storeFile = rootProject.file("debug.keystore")
                    storePassword = "android"
                    keyAlias = "androiddebugkey"
                    keyPassword = "android"
                } else {
                    val identity = File(external).canonicalFile
                    require(File(external).isAbsolute && identity.isFile &&
                        !identity.toPath().startsWith(rootDir.canonicalFile.toPath())) {
                        "Use a private debug keystore outside the checkout"
                    }
                    storeFile = identity
                    storePassword = required("ASU_DEBUG_STORE_PASSWORD")
                    keyAlias = required("ASU_DEBUG_ALIAS")
                    keyPassword = required("ASU_DEBUG_KEY_PASSWORD")
                }
            }
        }
    }
}
