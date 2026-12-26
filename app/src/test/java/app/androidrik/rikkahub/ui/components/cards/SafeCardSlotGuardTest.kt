package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeCardSlotGuardTest {
    @Test
    fun `placement guard rejects invisible mismatched or detached slots`() {
        val token = Any()
        val otherToken = Any()
        val attachToken = CardSlotAttachToken().apply { attached = true }
        val guard = CardSlotGuardState(visible = true, slotToken = token)

        assertTrue(shouldPlaceCardSlot(guard, token, attachToken))
        assertFalse(shouldPlaceCardSlot(guard, otherToken, attachToken))
        assertFalse(shouldPlaceCardSlot(guard, token, null))

        attachToken.attached = false
        assertFalse(shouldPlaceCardSlot(guard, token, attachToken))

        attachToken.attached = true
        guard.visible = false
        assertFalse(shouldPlaceCardSlot(guard, token, attachToken))
    }
}
