package com.example.asu

import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.PackageRulesStore.Tier
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PolicyHistoryTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test fun freshInstallRequiresExplicitActivation() {
        val modes = ModeStore(app)
        check(modes.get() == AsuMode.OFF)
        check(modes.setIfCurrent(AsuMode.ON, AsuMode.MONITOR) == null)
        check(PolicyHistory.recent(app).isEmpty())
    }

    @Test fun changesAreBoundedAnonymousAndClearDoesNotRevokeSettings() {
        val modes = ModeStore(app)
        val rules = PackageRulesStore(app)
        val pkg = "dev.example.privateapp"
        repeat(25) {
            check(modes.set(if (it % 2 == 0) AsuMode.ON else AsuMode.OFF))
            check(rules.setTier(pkg, if (it % 2 == 0) Tier.SOFT_BLOCK else Tier.ALLOW))
        }
        val other = app.createConfigurationContext(app.resources.configuration)
        val events = PolicyHistory.recent(other)
        check(events.size == 40 && events.count { it.second == PolicyHistory.Event.ON } == 10)
        check(pkg !in PolicyHistory.display(app))
        PolicyHistory.clear(app)
        check(PolicyHistory.recent(other).isEmpty())
        check(ModeStore(other).get() == AsuMode.ON && PackageRulesStore(other).tierOf(pkg) == Tier.SOFT_BLOCK)
        rules.resetToDefault()
        check(PolicyHistory.recent(app).single().second == PolicyHistory.Event.RESET)
        check(rules.allRules().isEmpty())
    }
}
