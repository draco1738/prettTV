package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class DeskPinsTest {
    private val app = "app:tv.example/.Player\$Main"
    private val show = "show:" + "f0".repeat(32)
    private val game = "game:10aBcd09"
    private val sports = "shortcut:sports"
    private val all = setOf(app, show, game, sports)
    private val defaults = listOf(app, show, game, sports)

    @Test fun emptyStateAlwaysHasThreeStablePositions() {
        val pins = DeskPins()
        assertEquals(listOf(null, null, null), pins.slots)
        assertNull(pins.wide)
        assertFalse(pins.expanded)
        assertEquals("v1|0||||", pins.encode())
        assertEquals(defaults.take(3), pins.resolve(all, defaults))
        assertEquals(listOf(null, null, null), pins.resolve(emptySet(), defaults))
    }

    @Test fun explicitSlotsReserveChoicesBeforeEarlierAutomaticOnes() {
        val pins = DeskPins().replace(2, app)
        assertEquals(listOf(show, game, app), pins.resolve(all, listOf("app:missing", app, app, show, show, game)))
        assertEquals(listOf(null, null, app), pins.resolve(all, listOf(app, app)))
    }

    @Test fun unavailablePickReturnsToTheSamePositionWhenAvailableAgain() {
        val pins = DeskPins().replace(1, sports)
        assertEquals(listOf(app, show, game), pins.resolve(all - sports, defaults))
        assertEquals(listOf(app, sports, show), pins.resolve(all, defaults))
        assertEquals(listOf(null, sports, null), pins.slots)
    }

    @Test fun clearingAssignmentFreesItForAutomaticSelection() {
        val pins = DeskPins().replace(0, sports).replace(0, null)
        assertEquals(DeskPins(), pins)
        assertEquals(listOf(sports, null, null), pins.resolve(all, listOf(sports)))
    }

    @Test fun swappingManualPositionsMovesWidthAndPreservesExpansion() {
        val pins = DeskPins(listOf(app, null, show), 0, true)
        val moved = pins.swap(2, 0)
        assertEquals(DeskPins(listOf(show, null, app), 2, true), moved)
        assertEquals(listOf(show, game, app), moved.resolve(all, defaults))
        assertEquals(moved, pins.replace(2, app))
        assertEquals(pins, moved.swap(2, 0))
    }

    @Test fun movingTwoAutomaticChoicesPinsOnlyThoseTwo() {
        val pins = DeskPins(wide = 1)
        val moved = pins.swap(0, 2, pins.resolve(all, defaults))
        assertEquals(DeskPins(listOf(game, null, app), 1), moved)
        assertEquals(listOf(game, sports, app), moved.resolve(all, listOf(sports, app, show)))
    }

    @Test fun replacementByVisibleAutomaticChoiceSwapsBothAndTheirEmphasis() {
        val pins = DeskPins(listOf(sports, null, null), wide = 1)
        val shown = pins.resolve(all, defaults)
        assertEquals(listOf(sports, app, show), shown)
        assertEquals(DeskPins(listOf(app, sports, null), wide = 0), pins.replace(0, app, shown))
        assertEquals(DeskPins(listOf(sports, app, null), wide = 1), pins.replace(1, app, shown))
        assertEquals(DeskPins(listOf(sports, null, game), wide = 1), pins.replace(2, game, shown))
    }

    @Test fun swappingWithEmptyPositionCannotDuplicateAutomaticChoice() {
        val pins = DeskPins(wide = 0)
        val moved = pins.swap(0, 2, listOf(show, null, null))
        assertEquals(listOf(null, null, show), moved.resolve(setOf(show), listOf(show, show)))
        assertEquals(2, moved.wide)
    }

    @Test fun invalidIndicesAndStaleEditorResultsLeaveStateAlone() {
        val pins = DeskPins(listOf(app, game, null), 1)
        assertEquals(pins, pins.replace(3, sports))
        assertEquals(pins, pins.swap(0, -1))
        assertEquals(pins, pins.swap(2, 2))
        assertEquals(pins, pins.swap(0, 2, listOf(app, app, null)))
        assertEquals(pins, pins.swap(0, 2, listOf(show, sports, game)))
        assertEquals(pins, pins.replace(0, sports, emptyList()))
    }

    @Test fun recordsRoundTripWithEmptyColumnsAndWideAtEitherEnd() {
        for (expanded in listOf(true, false)) for (wide in listOf(null, 0, 1, 2)) {
            for (keys in listOf(listOf(app, show, game), listOf(sports, null, null), listOf(null, app, null))) {
                val pins = DeskPins(keys, wide, expanded)
                assertEquals(pins, DeskPins.decode(pins.encode()))
            }
        }
        val compact = DeskPins(listOf("app:com.example/.Main", null, sports), 2, true)
        assertEquals("v1|1|2|app:com.example/.Main||shortcut:sports", compact.encode())
    }

    @Test fun badSchemaResetsAndBrokenIndividualValuesBecomeAutomatic() {
        for (raw in listOf(null, "", "v2|1|2|||", "v1|on|2|||", "v1|0|2||", "v1|1|2||||", "x".repeat(8_000)))
            assertEquals(DeskPins(), DeskPins.decode(raw))
        assertEquals(DeskPins(listOf(app, null, null), null, true),
            DeskPins.decode("v1|1|9|$app|$app|https://example.invalid"))
        assertEquals(DeskPins(listOf(show, null, null)), DeskPins.decode(DeskPins(listOf(show, show), 7).encode()))
    }

    @Test fun linksFreeTextAndNonDigestTitlesNeverReachStorageOrAutomaticPins() {
        val pins = DeskPins().replace(0, app)
        val invalid = listOf(
            "https://example.invalid", "app:https://example.invalid", "app:com.foo/.Player?token=abc",
            "app:com.foo/.Player\nsecond", "app:com.foo|$game", "app:" + "x".repeat(512), "shortcut:https",
            "show:A drama", "show:abcdefa", "show:" + "a".repeat(129), "game:watch://stream", "show:1234567x",
        )
        for (key in invalid) {
            assertEquals(key, pins, pins.replace(1, key))
            assertEquals(key, "v1|0||||", DeskPins(listOf(key)).encode())
            assertEquals(key, listOf(null, null, null), DeskPins().resolve(setOf(key), listOf(key)))
        }
    }

    @Test fun everyVisiblePairCanBeReorderedWithStableResolvedIdentity() {
        val choices = listOf(null, app, show, game)
        for (x in choices) for (y in choices) for (z in choices) {
            val original = listOf(x, y, z)
            if (original.filterNotNull().distinct().size != original.filterNotNull().size) continue
            val pins = DeskPins(original, wide = 2)
            val shown = pins.resolve(all, defaults)
            for (a in 0..2) for (b in 0..2) {
                val expected = shown.toMutableList().apply { this[a] = shown[b]; this[b] = shown[a] }
                val next = pins.swap(a, b, shown)
                assertEquals(expected, next.resolve(all, defaults))
                assertEquals(shown[2], expected[next.wide!!])
                assertEquals(expected, pins.replace(a, shown[b], shown).resolve(all, defaults))
            }
        }
    }
}
