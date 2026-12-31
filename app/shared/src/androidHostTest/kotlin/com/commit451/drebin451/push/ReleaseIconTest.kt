package com.commit451.drebin451.push

import android.graphics.Bitmap
import android.graphics.Color
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.initProjectImageLoader
import com.commit451.drebin451.model.App
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseIconTest {
    @Test
    fun usesTheProjectIconOnColdStartAndFallsBackToBundledArtwork() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val app = App(id = "owner:orbit", label = "Orbit")
        val initial = assertNotNull(context.releaseIcon(app))
        assertTrue(initial.sameAs(context.releaseIcon(app.copy(label = "orbit"))))
        assertFalse(initial.sameAs(context.releaseIcon(app.copy(label = "Another"))))
        val folder = assertNotNull(context.releaseIcon(app.copy(label = "42")))
        assertFalse(initial.sameAs(folder))
        assertTrue(folder.sameAs(context.releaseIcon(app.copy(label = "🎮"))))

        val png = ByteArrayOutputStream().apply {
            val image = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888)
            image.eraseColor(Color.MAGENTA)
            check(image.compress(Bitmap.CompressFormat.PNG, 100, this))
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hits = AtomicInteger()
        server.createContext("/v1/apps/${app.id}/icon") { exchange ->
            exchange.use {
                hits.incrementAndGet()
                if (it.requestHeaders.containsKey("Authorization") || it.requestURI.query != "v=one") {
                    it.sendResponseHeaders(404, -1)
                } else {
                    it.responseHeaders.add("Content-Type", "image/png")
                    it.sendResponseHeaders(200, png.size.toLong())
                    it.responseBody.write(png)
                }
            }
        }
        val original = Api.baseUrl
        server.start()
        try {
            Api.baseUrl = "http://127.0.0.1:${server.address.port}/v1"
            val url = "${Api.baseUrl}/apps/${app.id}/icon?v=one"
            initProjectImageLoader()
            val icon = assertNotNull(context.releaseIcon(app.copy(imageUrl = url)))
            assertEquals(144, icon.width)
            assertEquals(144, icon.height)
            assertEquals(Color.MAGENTA, icon.getPixel(72, 72))
            assertEquals(Color.TRANSPARENT, icon.getPixel(72, 8)) // Letterbox rather than stretch.
            initProjectImageLoader() // Starting the UI later must keep the same cache.
            assertTrue(icon.sameAs(context.releaseIcon(app.copy(imageUrl = url))))
            assertEquals(1, hits.get())
            assertTrue(initial.sameAs(context.releaseIcon(app.copy(imageUrl = url.replace("one", "gone")))))
            assertTrue(initial.sameAs(context.releaseIcon(app.copy(imageUrl = "${Api.baseUrl}/app-shares/invite/icon"))))
            assertEquals(2, hits.get())
        } finally {
            Api.baseUrl = original
            server.stop(0)
        }
    }
}
