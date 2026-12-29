package io.github.q0821.inkgo

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LearningTest {
    @Test fun everyDailyPuzzleShowsLegalWinningAndLosingLines() {
        val day = LocalDate.of(2026, 1, 1)
        val seen = mutableSetOf<Int>()
        for (i in 0L until LifePuzzle.COUNT) {
            val puzzle = LifePuzzle.forDate(day.plusDays(i))
            seen.add(puzzle.number)
            val opening = puzzle.board()
            assertEquals(if (puzzle.live) 1 else 2, opening.turn)
            assertEquals(puzzle.target, opening.group(puzzle.target.first()).toSet())
            for (move in listOf(puzzle.answer, *puzzle.ends.toTypedArray())) {
                val board = puzzle.board()
                val line = puzzle.line(move)
                for (ply in line) {
                    if (ply < 0) for (eye in puzzle.ends) assertFalse(board.play(eye))
                    assertTrue("題 ${puzzle.number}：${coordinate(ply, board.size)}", board.play(ply))
                }
                val lives = puzzle.live == (move == puzzle.answer)
                assertTrue(puzzle.target.all { (board.board[it] == 1) == lives })
                if (lives && board.turn == 2) for (eye in puzzle.ends) assertFalse(board.play(eye))
            }
        }
        assertEquals(LifePuzzle.COUNT, seen.size)
    }

    @Test fun dailyZoomKeepsAllSetupStonesAndAnswerCoordinatesVisible() {
        val day = LocalDate.of(2026, 1, 1)
        var touchesEdge = false
        var interior = false
        for (i in 0L until LifePuzzle.COUNT) {
            val puzzle = LifePuzzle.forDate(day.plusDays(i))
            val window = puzzle.window
            val board = puzzle.board()
            val size = board.size
            assertTrue(window.columns < size && window.rows < size)
            if (window.left == 0 || window.top == 0 || window.right == size || window.bottom == size) touchesEdge = true
            else interior = true
            for (p in board.board.indices) {
                if (board.board[p] != 0 || p == puzzle.answer || p in puzzle.ends) {
                    assertTrue(window.contains(p, size))
                    assertEquals(p, window.pointAt(p % size - window.left, p / size - window.top, size))
                }
            }
            assertEquals(-1, window.pointAt(window.columns, 0, size))
            assertEquals(-1, window.pointAt(0, window.rows, size))
        }
        assertTrue(touchesEdge && interior)
    }

    @Test fun attemptRetainsFirstAnswerAndHintAfterSuccessfulRetry() {
        val failed = Attempt().hint().answer(false)
        assertTrue(failed.needsReview)
        val retried = Attempt.decode(failed.answer(true).encode())
        assertEquals(false, retried.first)
        assertTrue(retried.hinted)
        assertTrue(retried.solved)
        assertFalse(retried.needsReview)
        assertTrue(Attempt().hint().answer(true, usedHint = true).needsReview)
    }

    @Test fun captureLessonPointsToActualLibertyOnPreviousBoard() {
        val match = Match(13, Rival.PAIR)
        for (p in listOf(0, 1, 15, 13)) assertTrue(match.play(p))
        val record = match.record()
        val lesson = requireNotNull(CaptureLesson.from(record))
        val board = Game(13)
        for (move in record.moves.take(lesson.ply)) assertTrue(board.play(move))
        assertEquals(setOf(0), lesson.stones)
        assertArrayEquals(intArrayOf(lesson.point), board.liberties(0))
        assertTrue(board.play(lesson.point))
        assertEquals(0, board.board[0])
        assertNull(CaptureLesson.from(record.copy(moves = record.moves.take(3))))
    }

    @Test fun sixPlyOpponentTakesUnprotectedCornerStoneOnThirteenLines() {
        val board = Game(13)
        for (move in listOf(0, 1, 84)) assertTrue(board.play(move))
        assertEquals(13, board.chooseMove(3))
        assertTrue(board.play(13))
        assertEquals(0, board.board[0])
    }
}
