package app.androidrik.rikkahub.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageExportUtilTest {

    @Test
    fun `resolveImageMimeAndExtension prefers probed mime and handles extensions`() {
        assertEquals("image/jpeg" to "jpg", resolveImageMimeAndExtension("shot.png", "image/jpeg"))
        assertEquals("image/jpeg" to "jpg", resolveImageMimeAndExtension("shot.bin", "image/jpg"))
        assertEquals("image/webp" to "webp", resolveImageMimeAndExtension("anim", "image/webp"))
        assertEquals("image/gif" to "gif", resolveImageMimeAndExtension("meme.unknown", "image/gif"))
        assertEquals("image/png" to "png", resolveImageMimeAndExtension("diagram.png", null))
        assertEquals("image/jpeg" to "jpg", resolveImageMimeAndExtension("photo.JPEG", null))
        assertEquals("image/webp" to "webp", resolveImageMimeAndExtension("sticker.webp", null))
        assertEquals("image/png" to "png", resolveImageMimeAndExtension("unknown.bin", null))
    }
}
