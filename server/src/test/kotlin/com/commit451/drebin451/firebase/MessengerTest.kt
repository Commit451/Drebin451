package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.push.PushData
import com.commit451.drebin451.push.PushTopics
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.Notification
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MessengerTest {

    private val app = App(
        id = "owner:game", label = "Private project", latestVersionName = "Internal preview",
        shareId = "test_app-0123456789_____", instanceId = "5b810976-f35c-4197-9cd6-56567100f909",
    )

    @Test
    fun `new version push stays data-only so Android handles the tap`() {
        val message = Messenger.buildNewVersionMessage(app, "version-1")
        assertEquals(PushTopics.appUpdates(app.id), message.privateField("topic"))
        assertEquals(null, message.privateField<Notification?>("notification"))
        val androidConfig = message.privateField<AndroidConfig>("androidConfig")
        assertEquals("high", androidConfig.privateField("priority"))
        assertEquals(null, androidConfig.privateField<Any?>("notification"))
    }

    @Test
    fun `topics carry only generic text and a non-granting link even after the last assignment is removed`() {
        val assigned = app.copy(organizationIds = listOf("studio"))
        val detached = assigned.copy(organizationIds = emptyList(), latestVersionName = "Next private release")
        val expected = mapOf(
            PushData.TITLE to "Drebin451",
            PushData.BODY to "A new release is available",
            PushData.APP_ID to app.id,
            PushData.DEEP_LINK to "https://drebin451.com/app/follow_${app.instanceId}/releases/version-1",
        )
        for (project in listOf(app, assigned, detached)) {
            val message = Messenger.buildNewVersionMessage(project, "version-1")
            assertEquals(expected, message.privateField("data"))
            assertEquals(expected, message.privateField<AndroidConfig>("androidConfig").privateField("data"))
        }
    }

    @Test
    fun `notification targets follow the project instance not its rotating share token`() {
        val target = Firebasis.followTarget(app)
        assertEquals(target, Firebasis.followTarget(app.copy(shareId = "another-invitation")))
        assertNotEquals(target, Firebasis.followTarget(app.copy(instanceId = "a-recreated-project")))
    }
}

private inline fun <reified T> Any.privateField(name: String): T {
    val field = javaClass.getDeclaredField(name)
    field.isAccessible = true
    @Suppress("UNCHECKED_CAST")
    return field.get(this) as T
}
