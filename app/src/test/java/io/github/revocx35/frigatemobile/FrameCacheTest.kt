package io.github.revocx35.frigatemobile

import android.graphics.Bitmap
import io.github.revocx35.frigatemobile.data.Frame
import io.github.revocx35.frigatemobile.data.frameCache
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FrameCacheTest {
    /** Kept pictures are bounded by bytes: the camera seen longest ago makes room. */
    @Test fun keepsAtMostItsSizeInPictures() {
        val picture = { Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888) } // 0.9 MB
        val cache = frameCache(maxBytes = 3 * 640 * 360 * 4)
        listOf("a", "b", "c").forEach { cache.put(it, Frame(picture())) }
        cache.get("a") // seen again: now the newest
        cache.put("d", Frame(picture()))
        assertNull(cache.get("b"))
        assertNotNull(cache.get("a"))
        assertNotNull(cache.get("d"))
        assertTrue(cache.size() <= cache.maxSize())
    }
}
