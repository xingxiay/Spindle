package com.spindle.vinyl.media

import com.spindle.vinyl.media.SessionChoice.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionChoiceTest {
    private fun session(
        id: String,
        playing: Boolean = false,
        since: Long = 0,
        ignored: Boolean = false,
        metadata: Boolean = true,
        order: Int = 0,
    ) = Candidate(id, id, ignored, playing, since, metadata, order)

    private fun choose(vararg all: Candidate<String>, picked: String? = null, pickedAt: Long = 0, shown: String? = null) =
        SessionChoice.choose(all.toList(), picked, pickedAt, shown)

    @Test
    fun nothingToShow() {
        val c = choose()
        assertNull(c.shown)
        assertFalse(c.keepPick)
    }

    @Test
    fun theMostRecentlyStartedPlayingSessionWins() {
        val c = choose(session("old", playing = true, since = 100), session("new", playing = true, since = 200), session("paused", since = 300))
        assertEquals("new", c.shown)
    }

    @Test
    fun aPlayingSessionReplacesTheShownPausedOne() {
        assertEquals("b", choose(session("a", since = 500), session("b", playing = true, since = 100), shown = "a").shown)
    }

    @Test
    fun pausingKeepsTheShownSession() {
        //"b" played more recently, but "a" is what is on screen
        assertEquals("a", choose(session("a", since = 100), session("b", since = 200), shown = "a").shown)
    }

    @Test
    fun aShownSessionThatIsGoneIsNotKept() {
        assertEquals("b", choose(session("b", since = 200), shown = "a").shown)
    }

    @Test
    fun withNothingPlayingOrShownTheLastPlayedWithMetadataWins() {
        val c = choose(
            session("bare", since = 900, metadata = false),
            session("older", since = 100),
            session("newer", since = 200),
        )
        assertEquals("newer", c.shown)
    }

    @Test
    fun theSystemsOrderBreaksTies() {
        assertEquals("first", choose(session("second", order = 1), session("first", order = 0)).shown)
    }

    @Test
    fun ignoredSessionsAreNeverChosenAutomatically() {
        assertEquals("b", choose(session("a", playing = true, since = 900, ignored = true), session("b", since = 1)).shown)
        assertNull(choose(session("a", playing = true, since = 900, ignored = true)).shown)
        //Not even the one already on screen, once it is ignored
        assertNull(choose(session("a", ignored = true), shown = "a").shown)
    }

    @Test
    fun theUsersPickStaysEvenWhenAnotherIsPlaying() {
        val c = choose(session("pick", playing = true, since = 100), session("b", playing = true, since = 900), picked = "pick", pickedAt = 500)
        assertEquals("pick", c.shown)
        assertTrue(c.keepPick)
    }

    @Test
    fun aPausedPickStaysWhileNothingStartedAfterIt() {
        val c = choose(session("pick"), session("b", playing = true, since = 400), picked = "pick", pickedAt = 500)
        assertEquals("pick", c.shown)
        assertTrue(c.keepPick)
    }

    @Test
    fun aPausedPickGivesWayToASessionStartedAfterIt() {
        val c = choose(session("pick"), session("b", playing = true, since = 600), picked = "pick", pickedAt = 500)
        assertEquals("b", c.shown)
        assertFalse(c.keepPick)
    }

    @Test
    fun anIgnoredSessionCannotOvertakeThePick() {
        val c = choose(session("pick"), session("b", playing = true, since = 600, ignored = true), picked = "pick", pickedAt = 500)
        assertEquals("pick", c.shown)
        assertTrue(c.keepPick)
    }

    @Test
    fun anIgnoredSessionCanBePicked() {
        val c = choose(session("pick", ignored = true), session("b", since = 100), picked = "pick", pickedAt = 500)
        assertEquals("pick", c.shown)
        assertTrue(c.keepPick)
    }

    @Test
    fun aPickThatIsGoneIsForgotten() {
        val c = choose(session("b", since = 100), picked = "gone", pickedAt = 500)
        assertEquals("b", c.shown)
        assertFalse(c.keepPick)
    }
}
