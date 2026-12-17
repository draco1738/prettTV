package fi.jommi.rivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardStyleTest {
    @Test fun floorsAndCapsProtectPortraitsAndQuietMotion() {
        for (amount in listOf(-1f, 0f, .5f, 1f, 2f)) {
            assertEquals(1f, CardStyle.artworkDepth(amount, enabled = false, covers = true), 0f)
            assertEquals(1f, CardStyle.artworkDepth(amount, enabled = true, covers = false), 0f)
        }
        assertEquals(1f, CardStyle.artworkDepth(-1f, true, true), 0f)
        assertEquals(1.014f, CardStyle.artworkDepth(.5f, true, true), .0001f)
        assertEquals(1.028f, CardStyle.artworkDepth(2f, true, true), .0001f)
        assertTrue(CardStyle.FOCUS_OUT_MS < CardStyle.FOCUS_IN_MS)
    }

    @Test fun titleFittingKeepsShortTitlesAndWrapsLongHeadings() {
        assertEquals(1f, CardStyle.titleScale(210f, 240f, true, 1f), 0f)
        assertEquals(.9f, CardStyle.titleScale(300f, 270f, true, 1f), .0001f)
        assertEquals(1f, CardStyle.titleScale(600f, 270f, true, 1f), 0f)
        assertEquals(.88f, CardStyle.titleScale(600f, 270f, false, 1f), 0f)
        assertEquals(.95f, CardStyle.titleScale(600f, 270f, false, 1.3f), 0f)
        assertEquals(1f, CardStyle.titleScale(300f, 270f, true, 1.3f), 0f)
    }

    @Test fun focusStrokesUseWholePhysicalPixelsAndPreserveTheAppShape() {
        for (unit in listOf(.667f, 1f, 1.04f, 1.5f, 2f)) {
            val focus = CardStyle.outlineWidth(unit, true)
            assertTrue(focus > CardStyle.outlineWidth(unit, false))
            assertEquals(focus.toInt().toFloat(), focus, 0f)
        }
        assertEquals(BalancedHomeLayout.CARD_RADIUS, CardStyle.radius(wide = true, favorite = true))
        assertEquals(36, CardStyle.radius(wide = false, favorite = true))
        assertEquals(15, CardStyle.radius(wide = false))
    }

    @Test fun captionsNeverInferResumeFromAProviderName() {
        assertEquals("Open", CardStyle.shortAction("Open HBO Max"))
        assertEquals("Open", CardStyle.shortAction("Open Resume"))
        assertEquals("Resume", CardStyle.shortAction("Resume"))
        assertEquals("", CardStyle.shortAction(""))
        assertEquals("Browse apps", CardStyle.shortAction("Browse apps"))
    }
}
