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
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.allViews
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationMember
import com.commit451.drebin451.model.OrganizationProject
import com.commit451.drebin451.model.OrganizationRole
import com.commit451.drebin451.model.OrganizationRole.Member
import com.commit451.drebin451.model.OrganizationRole.Owner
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
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1450dp")
class OrganizationsScreenTest {
    @Test
    fun switchingOrganizationsOnlyShowsControlsForTheOrganizationYouOwn() {
        var org = Organization(
            "a", "Studio", true,
            listOf(OrganizationMember("me", "Alex", Owner), OrganizationMember("member", "Morgan", Member)),
            listOf(OrganizationProject("me:one", "Orbit", "Alex")),
        )
        val joined = Organization(
            "b", "Beta", false,
            listOf(OrganizationMember("", "Jordan", Owner), OrganizationMember("me", "Alex", Member)),
            listOf(OrganizationProject("their:build", "Starlight", "Jordan")),
        )
        val changes = mutableListOf<Triple<String, String, OrganizationRole>>()
        val additions = mutableListOf<Triple<String, String, OrganizationRole>>()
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
                setRole = { id, uid, role ->
                    changes.add(Triple(id, uid, role))
                    org = org.copy(members = org.members.map { if (it.uid == uid) it.copy(role = role) else it })
                },
                addPerson = { id, address, role -> additions.add(Triple(id, address, role)) },
            )
            val navigator = AppNavigator(mutableListOf(OrganizationsRoute))
            activity.get().setContent {
                CompositionLocalProvider(LocalAppNavigator provides navigator) { OrganizationsScreen(vm) }
            }
            activity.windowFocusChanged(true)
            fun nodes(dialog: Boolean = false): List<SemanticsNode> {
                val main = shadowOf(Looper.getMainLooper())
                main.idle()
                val window = if (dialog) ShadowDialog.getLatestDialog()?.window else activity.get().window
                val root = window?.decorView?.allViews?.filterIsInstance<ViewRootForTest>()?.singleOrNull()
                    ?: return emptyList()
                // Robolectric does not draw a real window. Drive the lazy layout before inspecting it.
                repeat(4) {
                    Snapshot.sendApplyNotifications()
                    main.idleFor(Duration.ofMillis(32))
                    root.measureAndLayoutForTest()
                    root.updateSemanticsForTest()
                }
                return root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            }
            fun rows(dialog: Boolean = false): Map<String, SemanticsNode> =
                nodes(dialog).flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text to node }
                }.toMap()
            fun click(node: SemanticsNode) = assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
            fun waitFor(label: String, dialog: Boolean = false): Map<String, SemanticsNode> =
                generateSequence {
                    if (dialog) nodes() // Compose the dialog in the activity before reading the second window.
                    rows(dialog)
                }.take(20).firstOrNull { label in it } ?: error("Expected $label, got ${rows(dialog).keys}")
            fun expand(name: String, id: String, expected: String): Map<String, SemanticsNode> {
                assertTrue(rows().getValue(name).config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(id, vm.state.value.expandedId)
                return waitFor(expected)
            }
            val initial = rows()
            assertTrue("Your member ID" in initial && "New organization" in initial)
            val owned = expand(org.name, org.id, "Add member")
            assertTrue(owned.keys.containsAll(listOf("Morgan", "Remove", "Delete organization")), "${owned.keys}")
            assertEquals(ToggleableState.On, owned.getValue("Orbit").config[SemanticsProperties.ToggleableState])
            assertEquals(ToggleableState.Off, owned.getValue("Other").config[SemanticsProperties.ToggleableState])
            assertFalse("Leave organization" in owned)
            assertTrue("Alex (you)" in owned && "Owner" in owned && "Member" in owned)
            assertEquals(1, nodes().count { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Edit role" }
            }) // Only Morgan: Alex is the last owner.
            click(owned.getValue("Edit role"))
            val edit = waitFor("Save role", dialog = true)
            assertTrue(edit.getValue("Member").config[SemanticsProperties.Selected])
            assertTrue(SemanticsProperties.Disabled in edit.getValue("Save role").config)
            click(edit.getValue("Owner"))
            val warning = waitFor("An owner can change your role or remove you.", dialog = true)
            click(warning.getValue("Save role"))
            assertEquals(listOf(Triple(org.id, "member", Owner)), changes)
            val promoted = waitFor("Leave organization")
            assertTrue("Member" !in promoted && "Morgan" in promoted)
            assertEquals(2, vm.state.value.organizations.single { it.id == org.id }.ownerCount)
            // The new co-owner unshares Orbit while this owner is editing the roster.
            org = org.copy(projects = emptyList())
            click(promoted.getValue("Add member"))
            val add = waitFor("Add to Studio", dialog = true)
            assertTrue(add.getValue("Member").config[SemanticsProperties.Selected])
            val field = nodes(true).single { SemanticsActions.SetText in it.config }
            assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("  someone  ")))
            click(add.getValue("Owner"))
            click(waitFor("Add owner", dialog = true).getValue("Add owner"))
            assertEquals(listOf(Triple(org.id, "someone", Owner)), additions)
            val refreshed = waitFor("Shared projects (0)")
            assertEquals(
                ToggleableState.Off, refreshed.getValue("Orbit").config[SemanticsProperties.ToggleableState],
                "The picker should agree with the refreshed organization after a co-owner removes a project",
            )
            val member = expand(joined.name, joined.id, "Starlight")
            assertTrue("Leave organization" in member)
            assertTrue(member.keys.containsAll(listOf("Jordan", "Starlight", "Open", "Member", "Owner")))
            assertFalse(member.keys.any { it in setOf("Add member", "Edit role", "Remove", "Delete organization", "Orbit", "Other", "Morgan") })
            assertEquals(null, vm.state.value.error)
        } finally {
            activity.pause().stop().destroy()
            UserManager.set(previous)
        }
    }
}
