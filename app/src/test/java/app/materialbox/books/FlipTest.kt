package app.materialbox.books

import app.materialbox.books.ui.curl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipTest {
    private val w = 1080f; private val h = 2400f

    @Test fun liesFlatBeforeAndIsGoneAfter() = listOf(0f, 0.2f, 0.5f, 0.85f, 1f).forEach { grip ->
        val before = curl(0.0001f, grip, w, h)
        for (y in listOf(0f, h)) assertTrue("flat at $grip", w * before.x + y * before.y - before.fold < w * 0.02f)
        val after = curl(1f, grip, w, h)
        for (y in listOf(0f, h)) assertTrue("gone at $grip", 0 * after.x + y * after.y - after.fold > after.radius)
    }

    @Test fun followsTheFinger() = listOf(0.1f, 0.5f, 0.9f).forEach { grip ->
        for (i in 1..9) { val c = curl(i / 10f, grip, w, h); val finger = w * (1 - i / 10f) * c.x + h * grip * c.y; assertTrue("$grip $i", finger - c.fold in 0f..c.radius * 1.5f) }
    }

    @Test fun theCornerYouHoldComesFirst() {
        fun lifted(grip: Float, y: Float) = curl(0.2f, grip, w, h).let { w * it.x + y * it.y - it.fold }
        assertTrue(lifted(0.9f, h) > lifted(0.9f, 0f)); assertTrue(lifted(0.1f, 0f) > lifted(0.1f, h)); assertEquals(lifted(0.5f, 0f), lifted(0.5f, h), 1f)
    }
}
