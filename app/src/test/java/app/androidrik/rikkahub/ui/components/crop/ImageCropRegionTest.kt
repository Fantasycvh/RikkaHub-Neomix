package app.androidrik.rikkahub.ui.components.crop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.androidrik.search.ImageSearchRegion
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageCropRegionTest {

    @Test
    fun `full image frame produces 0 to 1 bounds`() {
        val region = computeNormalizedRegion(
            frame = Rect(100f, 50f, 500f, 250f),
            offset = Offset(100f, 50f),
            scale = 0.5f,
            imageWidth = 800f,
            imageHeight = 400f,
        )

        assertEquals(ImageSearchRegion(0.0, 0.0, 1.0, 1.0), region)
    }

    @Test
    fun `sub-region with zoom and pan maps accurately to normalized image coordinates`() {
        // 原图 1000x500，放大 2 倍后画布占据 [100..2100, 50..1050]
        // 裁剪框选在画布 [500..1300, 300..800] -> 原图 x: [200..600], y: [125..375]
        val region = computeNormalizedRegion(
            frame = Rect(500f, 300f, 1300f, 800f),
            offset = Offset(100f, 50f),
            scale = 2f,
            imageWidth = 1000f,
            imageHeight = 500f,
        )

        assertEquals(0.2, region.xMin, 1e-6)
        assertEquals(0.25, region.yMin, 1e-6)
        assertEquals(0.6, region.xMax, 1e-6)
        assertEquals(0.75, region.yMax, 1e-6)
    }

    @Test
    fun `out-of-bounds frame clamps cleanly inside 0 to 1`() {
        val region = computeNormalizedRegion(
            frame = Rect(-50f, -20f, 300f, 200f),
            offset = Offset(0f, 0f),
            scale = 1f,
            imageWidth = 200f,
            imageHeight = 100f,
        )

        assertEquals(ImageSearchRegion(0.0, 0.0, 1.0, 1.0), region)
    }

    @Test
    fun `degenerate inputs fall back safely to full image`() {
        assertEquals(
            ImageSearchRegion(),
            computeNormalizedRegion(Rect.Zero, Offset.Zero, 1f, 100f, 100f),
        )
        assertEquals(
            ImageSearchRegion(),
            computeNormalizedRegion(Rect(0f, 0f, 50f, 50f), Offset.Zero, 0f, 100f, 100f),
        )
        assertEquals(
            ImageSearchRegion(),
            computeNormalizedRegion(Rect(100f, 100f, 200f, 200f), Offset.Zero, 1f, 50f, 50f),
        )
    }
}
