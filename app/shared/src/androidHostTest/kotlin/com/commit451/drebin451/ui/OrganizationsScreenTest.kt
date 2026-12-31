package com.commit451.drebin451.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.core.view.allViews
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationMember
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.model.User
import com.commit451.drebin451.navigation.AppNavigator
import com.commit451.drebin451.navigation.LocalAppNavigator
import com.commit451.drebin451.navigation.OrganizationsRoute
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1024dp")
class OrganizationsScreenTest {
    @Test
    fun switchingOrganizationsOnlyShowsControlsForTheOrganizationYouOwn() {
        val org = Organization("a", "Studio", true, listOf(OrganizationMember("member", "Morgan")))
        val joined = Organization("b", "Beta", false)
        val previous = UserManager.current()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            UserManager.set(User(uid = "me"))
            val vm = OrganizationsViewModel(
                fetchOrganizations = { listOf(joined, org) },
                fetchProjects = {
                    PaginatedResponse(listOf(
                        App(id = "me:one", projectId = "one", label = "Orbit", organizationIds = listOf(org.id)),
                        App(id = "me:two", projectId = "two", label = "Other"),
                    ))
                },
            )
            val navigator = AppNavigator(mutableListOf(OrganizationsRoute))
            activity.get().setContent {
                CompositionLocalProvider(LocalAppNavigator provides navigator) { OrganizationsScreen(vm) }
            }
            activity.windowFocusChanged(true)
            fun rows(): Map<String, SemanticsNode> {
                val main = shadowOf(Looper.getMainLooper())
                main.idle()
                val root = activity.get().window.decorView.allViews.filterIsInstance<ViewRootForTest>().single()
                // Robolectric does not draw a real window. Drive the lazy layout before inspecting it.
                repeat(4) {
                    Snapshot.sendApplyNotifications()
                    main.idleFor(Duration.ofMillis(32))
                    root.measureAndLayoutForTest()
                    root.updateSemanticsForTest()
                }
                return root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text to node }
                }.toMap()
            }
            fun expand(name: String, id: String, expected: String): Map<String, SemanticsNode> {
                assertTrue(rows().getValue(name).config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(id, vm.state.value.expandedId)
                return generateSequence { rows() }.take(20).firstOrNull { expected in it }
                    ?: error("Expected $expected, got ${rows().keys}")
            }
            val initial = rows()
            assertTrue("Your member ID" in initial && "New organization" in initial)
            val owned = expand(org.name, org.id, "Add member")
            assertTrue(owned.keys.containsAll(listOf("Morgan", "Remove", "Delete organization")), "${owned.keys}")
            assertEquals(ToggleableState.On, owned.getValue("Orbit").config[SemanticsProperties.ToggleableState])
            assertEquals(ToggleableState.Off, owned.getValue("Other").config[SemanticsProperties.ToggleableState])
            assertFalse("Leave organization" in owned)
            val member = expand(joined.name, joined.id, "Leave organization")
            assertFalse(member.keys.any { it in setOf("Add member", "Remove", "Delete organization", "Orbit", "Other", "Morgan") })
            assertEquals(null, vm.state.value.error)
        } finally {
            activity.pause().stop().destroy()
            UserManager.set(previous)
        }
    }
}
