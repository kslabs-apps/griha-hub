package com.ks.streamflix.server.details

import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DetailsPictureReaderTest {
    @Test fun posterDownscalesWithoutUpscalingAndLogoPreservesTransparency() {
        val dir = Files.createTempDirectory("sf-details-pictures")
        val largePoster = dir.resolve("poster.jpg").also { path ->
            val img = BufferedImage(2400, 1600, BufferedImage.TYPE_INT_RGB).apply {
                createGraphics().run { color = Color.RED; fillRect(0, 0, width, height); dispose() }
            }
            check(ImageIO.write(img, "jpg", path.toFile()))
        }
        val smallBackdrop = dir.resolve("backdrop.jpg").also { path ->
            val img = BufferedImage(100, 80, BufferedImage.TYPE_INT_RGB)
            check(ImageIO.write(img, "jpg", path.toFile()))
        }
        val transparentLogo = dir.resolve("logo.png").also { path ->
            val img = BufferedImage(640, 320, BufferedImage.TYPE_INT_ARGB).apply {
                createGraphics().run { color = Color.BLUE; fillRect(0, 0, 320, 320); dispose() }
            }
            check(ImageIO.write(img, "png", path.toFile()))
        }
        val media = dir.resolve("Sample.mp4").also { Files.write(it, byteArrayOf(1)) }

        val service = DetailsService(dir.resolve("cache"))
        service.add(object : MetadataProvider {
            override val id = "fake"
            override val priority = 1
            override suspend fun details(item: Item, file: Path): PartialDetails? = null
            override suspend fun image(item: Item, file: Path, kind: ImageKind): Path? = when (kind) {
                ImageKind.POSTER -> largePoster
                ImageKind.BACKDROP -> smallBackdrop
                ImageKind.LOGO -> transparentLogo
            }
        })

        val item = Item(id = 1L, libraryId = 1L, kind = ItemKind.MOVIE, title = "Sample", size = 1L, container = "mp4")
        runBlocking {
            val posterOut = assertNotNull(service.image(item, media, ImageKind.POSTER, 320))
            val posterImg = ImageIO.read(posterOut.toFile())
            assertEquals(320 to 213, posterImg.width to posterImg.height)

            val backdropOut = assertNotNull(service.image(item, media, ImageKind.BACKDROP, 320))
            val backdropImg = ImageIO.read(backdropOut.toFile())
            assertEquals(100 to 80, backdropImg.width to backdropImg.height, "must never upscale small images")

            val logoOut = assertNotNull(service.image(item, media, ImageKind.LOGO, 320))
            val logoImg = ImageIO.read(logoOut.toFile())
            assertEquals(320 to 160, logoImg.width to logoImg.height)
            assertTrue((logoImg.getRGB(80, 80) ushr 24) == 255, "opaque half stays opaque")
            assertTrue((logoImg.getRGB(240, 80) ushr 24) == 0, "transparent half stays transparent")
        }
    }
}
