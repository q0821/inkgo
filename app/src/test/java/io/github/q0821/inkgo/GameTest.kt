package io.github.q0821.inkgo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTest {
    private fun game(vararg points: Int) = Game(9).apply {
        for (point in points) assertTrue("Illegal setup move: $point", play(point))
    }

    @Test fun edgesDoNotWrapOnAnyBoardSize() {
        for (size in listOf(9, 13, 19)) {
            val g = Game(size)
            assertTrue(g.play(size - 1))
            assertTrue(g.play(size * size - 1))
            assertTrue(g.play(size))
            assertArrayEquals(intArrayOf(size - 1), g.group(size - 1))
            assertFalse(g.play(size * size))
            assertFalse(g.play(-2))
            assertFalse(g.play(size))
            assertEquals(2, g.turn)
        }
    }

    @Test fun capturesWholeChainAndUndoRestoresPrisonersAndTurn() {
        val g = game(2, 0, 9, 1)
        val before = g.board.copyOf()
        assertEquals(setOf(0, 1), g.group(1).toSet())
        assertTrue(g.play(10))
        assertEquals(2, g.captures[1])
        assertEquals(0, g.board[0])
        assertEquals(0, g.board[1])
        assertTrue(g.group(1).isEmpty())
        assertTrue(g.play(-1))
        assertTrue(g.undo())
        assertEquals(2, g.captures[1])
        assertTrue(g.undo())
        assertEquals(0, g.captures[1])
        assertArrayEquals(before, g.board)
        assertEquals(1, g.turn)
        assertTrue(g.play(10))
    }

    @Test fun rejectsSuicideWithoutConsumingTurnOrChangingStones() {
        val g = game(1, -1, 9)
        val before = g.board.copyOf()
        assertFalse(g.play(0))
        assertArrayEquals(before, g.board)
        assertEquals(listOf(1, -1, 9), g.moves)
        assertEquals(2, g.turn)
    }

    @Test fun capturePrecedesSuicideAndKoSurvivesUndo() {
        val g = game(2, 1, 10, 9, 0)
        assertEquals(1, g.captures[1])
        assertFalse(g.play(1))
        assertTrue(g.play(80))
        assertTrue(g.play(-1))
        assertTrue(g.play(1))
        assertEquals(1, g.captures[2])
        assertEquals(0, g.board[0])
        repeat(3) { assertTrue(g.undo()) }
        assertEquals(0, g.captures[2])
        assertFalse(g.play(1))
    }

    @Test fun onlyConsecutivePassesEndPlayAndUndoReopensIt() {
        val g = game(-1, 40, -1)
        assertFalse(g.ended)
        assertEquals(-1, g.chooseMove(0))
        assertTrue(g.play(-1))
        assertTrue(g.ended)
        assertFalse(g.play(0))
        assertFalse(g.play(-1))
        assertTrue(g.undo())
        assertFalse(g.ended)
        assertTrue(g.play(0))
    }

    @Test fun emptyBoardIsNeutralExceptForKomi() {
        val score = game(-1, -1).score(emptySet())
        assertEquals(0, score.black)
        assertEquals(7.5, score.white, 0.0)
        assertTrue(score.territory.all { it == 0 })
    }

    @Test fun enclosedChainIsSuggestedAndCanBeRestoredWithoutEditingBoard() {
        // WWB......     White's only escape points (9, 10) are walled in.
        // ..B......     The opposite corner belongs to White.
        // BB.......
        val g = game(2, 0, 11, 1, 18, 79, 19, 71)
        val dead = g.estimateDead()
        assertEquals(setOf(0, 1), dead)
        val score = g.score(dead)
        assertEquals(8, score.black)
        assertEquals(10.5, score.white, 0.0)
        assertEquals(1, score.territory[0])
        assertEquals(1, score.territory[10])
        assertEquals(2, score.territory[80])
        assertEquals(0, score.territory[19])
        assertEquals(0, score.territory[40])
        val corrected = g.score(emptySet())
        assertEquals(4, corrected.black)
        assertEquals(12.5, corrected.white, 0.0)
        assertEquals(0, corrected.territory[0])
        assertEquals(setOf(0, 1), g.group(0).toSet())
    }

    @Test fun openAtariCanEscapeAndIsNotDead() {
        val g = game(1, 0)
        assertTrue(g.estimateDead().isEmpty())
        assertTrue(g.play(40))
        assertTrue(g.play(9))
        assertEquals(setOf(0, 9), g.group(0).toSet())
    }

    @Test fun twoEyesKeepASurroundedChainAlive() {
        // .W.WB
        // WWWWB
        // BBBBB
        val g = game(4, 1, 13, 3, 18, 9, 19, 10, 20, 11, 21, 12, 22)
        assertTrue(g.estimateDead().isEmpty())
        val score = g.score(emptySet())
        assertEquals(2, score.territory[0])
        assertEquals(2, score.territory[2])
    }

    @Test fun choosingMovesLeavesPositionIntactAndRespectsKo() {
        for (level in 0..2) {
            val g = game(2, 1, 10, 9, 0)
            val before = g.board.copyOf()
            val move = g.chooseMove(level)
            assertArrayEquals(before, g.board)
            assertEquals(listOf(2, 1, 10, 9, 0), g.moves)
            assertEquals(1, g.captures[1])
            assertTrue(move >= 0 && move != 1)
            assertTrue(g.play(move))
        }
    }

    private fun Game.canCaptureAtLeast(count: Int): Boolean {
        val color = turn
        val before = captures[color]
        for (point in board.indices) {
            if (!play(point)) continue
            val taken = captures[color] - before
            undo()
            if (taken >= count) return true
        }
        return false
    }

    @Test fun tacticalOpponentCanCaptureEvenIfWhiteExtends() {
        val g = game(2, 0, 9, 1)
        assertTrue(g.play(g.chooseMove(2)))
        if (g.captures[1] < 2) {
            assertTrue("White extends at its only liberty", g.play(10))
            assertTrue("Black can still capture the chain", g.canCaptureAtLeast(2))
        }
    }

    @Test fun tacticalOpponentRescuesTheChainFromImmediateCapture() {
        val g = game(2, 0, 9, 1, 80)
        assertTrue(g.play(g.chooseMove(2)))
        assertFalse("Black can no longer capture the chain in one move", g.canCaptureAtLeast(2))
    }

    @Test fun tacticalOpponentPrefersDoubleAtariOverAnImmediateCapture() {
        // Black can take White 80 at 71, or attack both two-stone chains at 21.
        // White can save either chain, but Black can then take the other one.
        val setup = intArrayOf(10, 19, 11, 20, 13, 22, 14, 23, 18, 80, 24, 72, 29, 74, 31, 76, 79, 54)
        for ((escape, capture) in listOf(28 to 32, 32 to 28)) {
            val g = game(*setup)
            assertEquals(21, g.chooseMove(2))
            assertTrue(g.play(21))
            assertTrue(g.play(escape))
            assertTrue(g.play(capture))
            assertEquals(2, g.captures[1])
        }
    }
}
