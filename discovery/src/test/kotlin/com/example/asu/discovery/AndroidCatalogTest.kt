package com.example.asu.discovery

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.MediaStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class AndroidCatalogTest {
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val catalog = AndroidCatalog(app)
    private val pkg = "sample.reader"

    private fun install(id: String = pkg, uidNumber: Int = 15321, stamp: Long = 100,
                        title: String = "Pemutar Musik", launcher: String = "Lagu Pilihan",
                        enabledApp: Boolean = true): ComponentName {
        val owner = ApplicationInfo().apply {
            packageName = id
            uid = uidNumber
            enabled = enabledApp
            nonLocalizedLabel = title
        }
        packages.installPackage(PackageInfo().apply {
            packageName = id
            applicationInfo = owner
            firstInstallTime = stamp
            lastUpdateTime = stamp + 1
            longVersionCode = 3
        })
        return addActivity(owner, "Home", IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }, launcher)
    }

    private fun addActivity(owner: ApplicationInfo, suffix: String, filter: IntentFilter,
                            label: String = suffix, exposed: Boolean = true): ComponentName {
        val a = ActivityInfo().apply {
            applicationInfo = owner
            packageName = owner.packageName
            name = "${owner.packageName}.$suffix"
            nonLocalizedLabel = label
            exported = exposed
            enabled = true
        }
        val id = ComponentName(a.packageName, a.name)
        packages.addOrUpdateActivity(a)
        packages.addIntentFilterForActivity(id, filter)
        return id
    }

    private fun find() = catalog.visible().singleOrNull { it.handler.component.pkg == pkg }

    @Test fun localizedLabelsReread() {
        install(title = "Bibliothèque", launcher = "Perpustakaan")
        check(find()!!.labels == setOf("Bibliothèque", "Perpustakaan"))
        packages.getInternalMutablePackageInfo(pkg).applicationInfo!!.nonLocalizedLabel = "Library"
        check(find()!!.labels == setOf("Library", "Perpustakaan"))
    }

    @Test fun unsafeLabelDoesNotHidePackage() {
        install(title = "Fake\ntrusted", launcher = "evil\u202eapp")
        val c = find()!!
        check(c.labels.isEmpty() && c.handler.component.pkg == pkg)
    }

    @Test fun removalAndReinstallChangeIdentity() {
        check(find() == null)
        install()
        val first = find()!!
        packages.removePackage(pkg)
        check(find() == null)
        install(stamp = 180)
        val second = find()!!
        check(first.handler != second.handler && second.handler.firstInstalledAt == 180L)
    }

    @Test fun disabledLauncherHidden() {
        val id = install()
        check(find() != null)
        app.packageManager.setComponentEnabledSetting(id, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
        check(find() == null)
    }

    @Test fun disabledApplicationHidden() {
        install(enabledApp = false)
        check(find() == null)
    }

    @Test fun oneDomainIsNotABrowser() {
        install()
        val owner = packages.getInternalMutablePackageInfo(pkg).applicationInfo!!
        addActivity(owner,"Link",IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addDataScheme("https")
            addDataAuthority("example.invalid",null)
        })
        check(Capability.BROWSER !in find()!!.capabilities)
    }

    @Test fun eligibleIntentFiltersOnly() {
        install()
        val owner = packages.getInternalMutablePackageInfo(pkg).applicationInfo!!
        check(find()!!.capabilities == setOf(Capability.LAUNCH))
        addActivity(owner, "Private", IntentFilter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }, exposed = false)
        check(Capability.CAMERA !in find()!!.capabilities)
        addActivity(owner, "Web", IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addDataScheme("https")
        })
        addActivity(owner, "Text", IntentFilter(Intent.ACTION_SENDTO).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("smsto")
        })
        val lens = addActivity(owner, "Camera", IntentFilter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        })
        addActivity(owner, "Music", IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_MUSIC)
        })
        check(find()!!.capabilities == setOf(Capability.LAUNCH, Capability.BROWSER, Capability.CAMERA,
            Capability.MUSIC, Capability.MESSAGING))
        app.packageManager.setComponentEnabledSetting(lens, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
        check(Capability.CAMERA !in find()!!.capabilities)
        check(shadowOf(app).nextStartedActivity == null)
    }

    @Test fun audioViewerNotGrantedToOtherApps() {
        install()
        val other = install("sample.other", uidNumber = 15322)
        addActivity(packages.getInternalMutablePackageInfo(pkg).applicationInfo!!, "Play",
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("content")
                addDataType("audio/*")
            })
        val all = catalog.visible()
        check(Capability.MUSIC in all.single { it.handler.component.pkg == pkg }.capabilities)
        check(Capability.MUSIC !in all.single { it.handler.component.pkg == other.packageName }.capabilities)
    }
}
