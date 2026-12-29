package io.github.q0821.inkgo

import org.junit.Assert.*
import org.junit.Test

class MatchTest {
    @Test fun whitePlayerStartsAfterBlackAndCanUndoOnlyTheirOwnRound() {
        val match = Match(13, Rival.PRACTICE, playWhite = true)
        assertTrue(match.computerTurn)
        assertTrue(match.play(84))
        assertFalse(match.computerTurn)
        assertFalse(match.canUndo)
        assertTrue(match.play(85))
        assertTrue(match.computerTurn)
        assertTrue(match.play(86))
        val restored = Record.decode(match.record().encode()).restore()
        assertTrue(restored.playWhite)
        restored.undo()
        assertEquals(listOf(84), restored.game.moves)
        assertFalse(restored.computerTurn)
    }

    @Test fun whitePlayerStartsHandicapGameAndUndoKeepsBlackSetup() {
        val match = Match(13, Rival.PRACTICE, handicap = 4, playWhite = true)
        assertFalse(match.computerTurn)
        assertTrue(match.play(84))
        assertTrue(match.computerTurn)
        assertTrue(match.play(85))
        match.undo()
        assertFalse(match.computerTurn)
        assertTrue(match.game.moves.isEmpty())
        assertEquals(4, match.game.board.count { it == 1 })
        assertFalse(Record.decode("1|13|PRACTICE|PLAY|84||0").playWhite)
    }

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

    @Test fun fixedHandicapStartsWhiteOnEachBoardSize() {
        for (size in listOf(9, 13, 19)) {
            val edge = if (size == 9) 2 else 3
            val opposite = size - 1 - edge
            val middle = size / 2
            fun point(x: Int, y: Int) = y * size + x
            val openings = listOf(
                point(opposite, edge), point(edge, opposite), point(opposite, opposite),
                point(edge, edge), point(edge, middle), point(opposite, middle),
                point(middle, edge), point(middle, opposite)
            )
            for (count in 2..9) {
                val game = Game(size, count)
                val centered = count in setOf(5, 7, 9)
                val expected = openings.take(count - if (centered) 1 else 0).toMutableSet()
                if (centered) expected.add(point(middle, middle))
                assertEquals(expected, game.board.indices.filter { game.board[it] == 1 }.toSet())
                assertFalse(game.play(expected.first()))
                assertTrue(game.play(0))
                assertEquals(2, game.board[0])
                assertTrue(game.undo())
                assertEquals(expected, game.board.indices.filter { game.board[it] == 1 }.toSet())
            }
        }
    }

    @Test fun handicapSurvivesSaveUndoAndSgfWithoutCountingSetupAsMoves() {
        val m = Match(9, Rival.PRACTICE, handicap = 6)
        assertTrue(m.computerTurn)
        assertFalse(m.canUndo)
        assertTrue(m.play(0))
        assertTrue(m.play(1))
        assertTrue(m.play(9))

        val record = Record.decode(m.record().encode())
        val restored = record.restore()
        assertArrayEquals(m.game.board, restored.game.board)
        assertEquals(2.5, restored.game.score(emptySet()).white, 0.0)
        assertTrue(record.sgf().endsWith("KM[0.5]HA[6]PL[W]AB[gc][cg][gg][cc][ce][ge];W[aa];B[ba];W[ab])"))

        restored.undo()
        assertEquals(listOf(0), restored.game.moves)
        assertEquals(1, restored.game.turn)
        assertFalse(restored.canUndo)
        restored.undo()
        assertEquals(2, restored.game.board[0])
        assertEquals(1, restored.game.board[24])
    }

    @Test fun pairCanUndoFirstWhiteMoveButNotRemoveHandicapStones() {
        val m = Match(9, Rival.PAIR, handicap = 2)
        assertTrue(m.play(0))
        assertTrue(m.canUndo)
        m.undo()
        assertFalse(m.canUndo)
        assertEquals(2, m.game.turn)
        assertEquals(1, m.game.board[24])
        assertEquals(0, m.game.board[0])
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
