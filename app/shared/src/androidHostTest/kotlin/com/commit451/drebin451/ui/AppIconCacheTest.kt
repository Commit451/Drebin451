package com.commit451.drebin451.ui

import android.graphics.Bitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.asPainter
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.ConnectivityChecker
import coil3.network.HttpException
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import com.kmpalette.generatePalette
import com.kmpalette.loader.PainterLoader
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppIconCacheTest {
    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun cachesVersionedIconsAndBypassesBothCachesForSharePreviews() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val png = ByteArrayOutputStream().apply {
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff2277aa.toInt())
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, this))
        }.toByteArray()
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.use {
                hits.incrementAndGet()
                it.responseHeaders.add("Content-Type", "image/png")
                val preview = it.requestURI.path.startsWith("/app-shares/")
                it.responseHeaders.add("Cache-Control", if (preview) "no-store" else "public, max-age=86400")
                it.sendResponseHeaders(200, png.size.toLong())
                it.responseBody.write(png)
            }
        }
        val root = "http://127.0.0.1:${server.address.port}"
        val icon = "$root/apps/project/icon?v=1"
        val preview = "$root/app-shares/test/icon"
        val client = HttpClient(CIO)
        val disk = DiskCache.Builder().directory(context.cacheDir.resolve("test-icons")).build()
        val loader = ImageLoader.Builder(context)
            .diskCache(disk)
            .components {
                add(KtorNetworkFetcherFactory(
                    httpClient = { client },
                    connectivityChecker = { ConnectivityChecker.ONLINE },
                ))
            }
            .build()
        suspend fun load(url: String, sharePreview: Boolean = false): SuccessResult {
            val result = loader.execute(appIconRequest(context, url, sharePreview))
            if (result is ErrorResult) throw result.throwable
            return assertIs<SuccessResult>(result)
        }
        server.start()
        try {
            assertEquals(DataSource.NETWORK, load(icon).dataSource)
            val cached = load(icon)
            assertEquals(DataSource.MEMORY_CACHE, cached.dataSource)
            assertFalse(cached.request.allowHardware)
            val source = IconPaletteSource(icon)
            source.onLoaded(cached.request.data, cached.image.asPainter(context))
            val bitmap = PainterLoader(Density(1f), LayoutDirection.Ltr).load(assertNotNull(source.painter))
            assertNotNull(bitmap.generatePalette().dominantSwatch)
            loader.memoryCache!!.clear()
            assertEquals(DataSource.DISK, load(icon).dataSource)
            assertEquals(1, hits.get())
            assertEquals(DataSource.NETWORK, load("$root/apps/project/icon?v=2").dataSource)

            assertEquals(DataSource.NETWORK, load(preview, sharePreview = true).dataSource)
            assertNull(disk.openSnapshot(preview)?.use { it.data })
            assertEquals(DataSource.NETWORK, load(preview, sharePreview = true).dataSource)

            // Simulate stale entries from before the fix. Revocation must beat both caches.
            assertEquals(DataSource.NETWORK, load(preview).dataSource)
            assertNotNull(disk.openSnapshot(preview)?.use { it.data })
            assertEquals(DataSource.MEMORY_CACHE, load(preview).dataSource)
            server.removeContext("/")
            val revoked = loader.execute(appIconRequest(context, preview, sharePreview = true))
            val error = assertIs<ErrorResult>(revoked)
            assertEquals(404, assertIs<HttpException>(error.throwable).response.code)
        } finally {
            server.stop(0)
            loader.shutdown()
            disk.shutdown()
            client.close()
        }
    }
}
