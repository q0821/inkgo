package io.github.q0821.inkgo

import org.junit.Assert.*
import org.junit.Test

class MatchTest {
    @Test fun consecutivePassesScoreAndResumeWithoutLosingStones() {
        val m = Match(9, Rival.PAIR)
        for (p in listOf(2, -1, 13, 66, -1)) assertTrue(m.play(p))
        assertEquals(Stage.PLAY, m.stage)
        m.play(-1)
        assertEquals(Stage.RESULT, m.stage)
        assertFalse(m.play(7))
        val restored = Record.decode(m.record().encode()).restore()
        assertEquals(Stage.RESULT, restored.stage)
        assertEquals("白勝 6.5 目", restored.game.score(restored.dead).result())
        restored.count()
        restored.resume()
        assertEquals(listOf(2,-1,13,66), restored.game.moves)
        assertTrue(restored.play(7))
    }

    @Test fun manualDeadChainAndResultPersistInSgf() {
        val m = Match(9, Rival.PAIR)
        for (p in listOf(20,60,21,61)) m.play(p)
        m.count()
        m.mark(61)
        m.confirm()
        val record = Record.decode(m.record().encode())
        assertEquals(setOf(60,61), record.restore().dead)
        assertTrue(record.sgf().endsWith("RE[B+73.5];B[cc];W[gg];B[dc];W[hg]MA[gg][hg])"))
        m.count()
        m.resume()
        assertEquals(4, m.game.moves.size)
        assertTrue(m.dead.isEmpty())
    }

    @Test fun savedEngineGamesResumeWithTheSameOpponentAndTurn() {
        val practice = Match(9, Rival.PRACTICE)
        assertTrue(practice.play(40))
        val restored = Record.decode(practice.record().encode()).restore()
        assertEquals(Rival.PRACTICE, restored.rival)
        assertEquals(listOf(40), restored.game.moves)
        assertTrue(restored.computerTurn)
        assertTrue(restored.play(20))
        assertFalse(restored.computerTurn)

        val existing = Record.decode("1|9|GNU|PLAY|40|").restore()
        assertEquals(Rival.GNU, existing.rival)
        assertTrue(existing.computerTurn)
    }

    @Test fun undoDuringOrAfterWhiteTurnAlwaysReturnsToBlack() {
        val m = Match(19, Rival.FIRST)
        m.play(3)
        m.undo()
        assertTrue(m.game.moves.isEmpty())
        m.play(25)
        m.play(31)
        m.undo()
        assertTrue(m.game.moves.isEmpty())
        assertEquals("J19", coordinate(8,19))
        assertEquals("T1", coordinate(360,19))
    }
}
