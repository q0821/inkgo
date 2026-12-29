package io.github.q0821.inkgo

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LearningTest {
    @Test fun hundredDayCycleHasUniqueSetupsAndIncreasingReadingDepth() {
        val day = LocalDate.of(2026, 12, 31)
        val seen = mutableSetOf<List<Int>>()
        for (i in 0 until 100) {
            val puzzle = LifePuzzle.at(LifePuzzle.index(day, day.plusDays(i.toLong())))
            assertEquals(i, puzzle.number)
            assertTrue(seen.add(puzzle.board().board.toList()))
            val depth = 1 + i / 20 * 2
            assertTrue(puzzle.depth == depth || (depth == 9 && puzzle.depth == 11))
            checkPuzzle(puzzle)
        }
        assertEquals(0, LifePuzzle.index(day, day.plusDays(100)))
        assertEquals(99, LifePuzzle.index(day, day.minusDays(1)))
    }

    @Test fun oldAttemptsReopenTheOriginalThirtyPositions() {
        val old = Attempt.decode("false|true|false|true")
        assertEquals(-1, old.number)
        assertTrue(old.needsReview)
        for (i in 0L until 30L) {
            val puzzle = LifePuzzle.legacy(LocalDate.ofEpochDay(i))
            assertEquals(i.toInt(), puzzle.number)
            val layout = i.toInt() / 2
            assertEquals((3 + layout / 3) * 13 + 3 + layout % 3 * 2, puzzle.answer)
            checkPuzzle(puzzle)
        }
    }

    private fun checkPuzzle(puzzle: LifePuzzle) {
        val game = puzzle.board()
        val seed = puzzle.target.first()
        val size = game.size
        val view = puzzle.window
        val area = game.liberties(seed)
        assertEquals(puzzle.target, game.group(seed).toSet())
        assertEquals(puzzle.firstColor, game.turn)
        assertTrue(view.columns < size && view.rows < size)
        assertEquals(-1, view.pointAt(view.columns, 0, size))
        assertEquals(-1, view.pointAt(0, view.rows, size))
        for (p in game.board.indices) {
            if (game.board[p] == 0 && p !in area) continue
            assertTrue(view.contains(p, size))
            assertEquals(p, view.pointAt(p % size - view.left, p / size - view.top, size))
        }
        assertTrue(puzzle.answer in area)
        for (point in area) {
            val path = requireNotNull(puzzle.line(point))
            assertEquals(point, path.first())
            for (p in path) {
                assertTrue(view.contains(p, size))
                assertTrue("題 ${puzzle.number + 1}：${coordinate(p, size)}", game.play(p))
            }
            val lives = puzzle.live == (point == puzzle.answer)
            assertTrue(puzzle.target.all { (game.board[it] == puzzle.defender) == lives })
            if (lives) assertTrue("缺兩眼：${puzzle.number + 1}", twoEyes(game, seed))
            repeat(path.size) { game.undo() }

            // Check every legal local defense, not just the example line.
            assertTrue(game.play(point))
            assertEquals("題 ${puzzle.number + 1}：${coordinate(point, size)}", lives, survives(game, seed, puzzle.defender))
            game.undo()
        }
    }

    // In these enclosed shapes every inner point touches the same wall. Two disconnected
    // areas with liberties are independent eyes, even if they contain trapped stones.
    private fun twoEyes(game: Game, seed: Int): Boolean {
        val liberties = game.liberties(seed)
        if (liberties.size < 2) return false
        val connected = mutableSetOf(liberties.first())
        val queue = ArrayDeque(connected)
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            for (q in intArrayOf(p - 1, p + 1, p - game.size, p + game.size)) {
                if (game.board[q] != game.board[seed] && connected.add(q)) queue.add(q)
            }
        }
        return liberties.any { it !in connected }
    }

    private fun survives(game: Game, seed: Int, defender: Int): Boolean {
        if (game.board[seed] == 0) return false
        if (twoEyes(game, seed)) return true
        val defend = game.turn == defender
        for (point in game.liberties(seed)) {
            if (!game.play(point)) continue
            val survives = survives(game, seed, defender)
            game.undo()
            if (survives == defend) return defend
        }
        if (!defend) return true
        check(game.play(-1))
        val lives = survives(game, seed, defender)
        game.undo()
        return lives
    }

    @Test fun attemptRetainsFirstAnswerAndHintAfterSuccessfulRetry() {
        val failed = Attempt(number = 99).hint().answer(false)
        assertTrue(failed.needsReview)
        val retried = Attempt.decode(failed.answer(true).encode())
        assertEquals(false, retried.first)
        assertEquals(99, retried.number)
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
