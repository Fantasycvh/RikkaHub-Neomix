package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class CardPoolAndScrollZonesTest {
    @Test
    fun onlyAnIdleMeasuredVisibleSingleChartCanSkipInitialSettle() {
        val pool = CardPoolManager()
        val slot = CardKey.of("${Uuid.random()}:0:chart", 0, "chart").slotKey()
        val other = CardKey.of("${Uuid.random()}:1:html", 0, "html").slotKey()
        val viewport = VerticalBounds(20f, 460f)
        pool.registerCandidate(slot, 0)
        assertFalse(pool.canStartInitialChart(slot, viewport))
        pool.updateBounds(slot, 470f, 700f)
        assertFalse(pool.canStartInitialChart(slot, viewport))
        pool.updateBounds(slot, 120f, 400f)
        assertTrue(pool.canStartInitialChart(slot, viewport))
        assertFalse(pool.canStartInitialChart(null, viewport))
        assertFalse(pool.canStartInitialChart(slot, null))
        pool.registerCandidate(other, 0)
        assertFalse(pool.canStartInitialChart(slot, viewport))
        pool.unregisterCandidate(other)
        pool.pinCard(slot, 1)
        assertFalse(pool.canStartInitialChart(slot, viewport))
    }

    @Test
    fun chartEditsKeepThePoolSlotButInvalidateTheRetainedDocument() {
        val pool = CardPoolManager()
        val id = "${Uuid.random()}:0:chart"
        fun key(body: String): CardWebViewKey {
            val document = CardKey.of(id, 0, body)
            return CardWebViewKey(document.slotKey(), false, chartDocumentHash = document.contentHash)
        }
        val original = key("first")
        val edited = key("second")
        pool.pinCard(original.card, 1)
        val activation = requireNotNull(pool.activationOf(original.card))
        fun reusable(candidate: CardWebViewKey) = isRetainedCardReusable(
            original, activation, 0, candidate, pool.activationOf(candidate.card), 0, false,
        )
        assertTrue(reusable(key("first")))
        assertTrue(pool.activationOf(edited.card) === activation)
        assertFalse(reusable(edited))
        pool.detachCandidate(original.card)
        assertTrue(pool.isDetached(edited.card))
        pool.registerCandidate(edited.card, 0)
        assertFalse(pool.isDetached(original.card))
        pool.unregisterCandidate(edited.card)
        assertFalse(reusable(original))
    }

    @Test
    fun `pool respects maxActiveCards prioritizes center and pins and maps string row keys`() {
        val pool = CardPoolManager()
        val m1 = Uuid.random()
        val m2 = Uuid.random()
        val m3 = Uuid.random()
        val c1 = CardKey.of("$m1:0:card:0", 0, "1").slotKey()
        val c2 = CardKey.of("$m2:0:card:0", 0, "2").slotKey()
        val c3 = CardKey.of("$m3:0:card:0", 0, "3").slotKey()

        pool.registerCandidate(c1, 0)
        pool.registerCandidate(c2, 1)
        pool.registerCandidate(c3, 2)
        pool.updateBounds(c1, 0f, 200f)
        pool.updateBounds(c2, 420f, 580f)
        pool.updateBounds(c3, 780f, 960f)

        val rowKeys = mapOf(
            m1.toString() to m1,
            "${m2}:slice:0" to m2,
            m3.toString() to m3,
        )
        pool.updateViewport(
            visibleRowKeys = rowKeys.keys,
            keyToMessageId = rowKeys.mapValues { it.value.toString() },
            orderedMessageIds = listOf(m1, m2, m3).map { it.toString() },
            limit = 2,
            viewport = VerticalBounds(0f, 1000f),
        )
        assertEquals(2, pool.activeKeysSnapshot().size)
        assertTrue(pool.isActive(c2)) // nearest center (500f)

        // Manual pin wakes c3 within cap 2 without exceeding 2
        pool.pinCard(c3, limit = 2, depth = 2)
        assertEquals(2, pool.activeKeysSnapshot().size)
        assertTrue(pool.isActive(c3))
    }

    @Test
    fun `keep alive and preserveActiveDuringIme retain offscreen spare slots`() {
        val pool = CardPoolManager()
        val m1 = Uuid.random()
        val m2 = Uuid.random()
        val c1 = CardKey.of("$m1:0:card:0", 0, "1").slotKey()
        val c2 = CardKey.of("$m2:0:card:0", 0, "2").slotKey()

        pool.registerCandidate(c1, 0)
        pool.registerCandidate(c2, 1)
        pool.updateBounds(c1, 100f, 300f)
        pool.updateBounds(c2, 1200f, 1400f)

        pool.reconcileVisible(
            visibleMessageIds = setOf(m1.toString(), m2.toString()),
            limit = 2,
            viewport = VerticalBounds(0f, 1500f),
            messageIndexById = mapOf(m1.toString() to 0, m2.toString() to 1),
            activeMessageIds = setOf(m1.toString(), m2.toString()),
        )
        assertTrue(pool.isActive(c1))
        assertTrue(pool.isActive(c2))

        // IME shrinks viewport above c2; preserveActiveDuringIme keeps c2 alive
        pool.reconcileVisible(
            visibleMessageIds = setOf(m1.toString()),
            limit = 2,
            viewport = VerticalBounds(0f, 400f),
            messageIndexById = mapOf(m1.toString() to 0, m2.toString() to 1),
            activeMessageIds = setOf(m1.toString(), m2.toString()),
            preserveActiveDuringIme = true,
        )
        assertTrue(pool.isActive(c2))

        // Node > 6 hops away and far outside margin is evicted when IME closed
        val farMsgs = (0..10).map { Uuid.random().toString() }
        val near = CardKey.of("${farMsgs[0]}:0:card:0", 0, "near").slotKey()
        val far = CardKey.of("${farMsgs[9]}:0:card:0", 0, "far").slotKey()
        pool.disposeAll()
        pool.registerCandidate(near, 0)
        pool.pinCard(far, limit = 2, depth = 9)
        pool.detachCandidate(far)
        pool.updateBounds(near, 0f, 200f)
        pool.reconcileVisible(
            visibleMessageIds = setOf(farMsgs[0]),
            limit = 2,
            viewport = VerticalBounds(0f, 500f),
            messageIndexById = farMsgs.withIndex().associate { (i, id) -> id to i },
            activeMessageIds = farMsgs.toSet(),
            keepAliveMarginPx = 100f,
            preserveActiveDuringIme = false,
        )
        assertTrue(pool.isActive(near))
        assertFalse(pool.isActive(far))
    }

    @Test
    fun `height cache evicts oldest beyond 256 entries`() {
        val pool = CardPoolManager()
        val keys = (0..260).map { CardKey.of("m:$it", 0, "$it") }
        keys.forEachIndexed { idx, key -> pool.saveHeight(key, 100 + idx) }
        assertNull(pool.height(keys[0]))
        assertEquals(360, pool.height(keys[260]))
    }

    @Test
    fun `scroll zone hit tests enforce bounds and capture height limit`() {
        assertTrue(isCardTouchCaptureHeightAllowed(0f, 48f))
        assertFalse(isCardTouchCaptureHeightAllowed(0f, 200f))
        val zones = CardScrollZones(
            listOf(
                CardScrollZone(10f, 20f, 110f, 80f, canScrollUp = true, canScrollDown = false, canScrollLeft = false, canScrollRight = true, captureTouch = false),
            ),
        )
        assertTrue(zones.canScrollAt(50f, 40f, fingerDown = true))
        assertFalse(zones.canScrollAt(50f, 40f, fingerDown = false))
        assertTrue(zones.canScrollHorizontalAt(50f, 40f, fingerRight = false))
        assertFalse(zones.canScrollHorizontalAt(50f, 40f, fingerRight = true))
        assertFalse(zones.hasAnyGestureAt(5f, 40f))
    }
}
