package io.github.q0821.inkgo

import kotlin.math.abs
import kotlin.random.Random

data class Score(val black: Int, val white: Double, val territory: IntArray)

private const val BLACK = 1
private const val WHITE = 2
private const val PASS = -1

internal fun komiFor(handicap: Int) = if (handicap == 0) 7.5 else 0.5

internal fun colorAt(handicap: Int, ply: Int) =
    if ((ply % 2 == 0) == (handicap == 0)) BLACK else WHITE

internal fun handicapStones(size: Int, handicap: Int): IntArray {
    require(handicap == 0 || handicap in 2..9)
    if (handicap == 0) return IntArray(0)
    val low = if (size == 9) 2 else 3
    val high = size - 1 - low
    val mid = size / 2
    val stones = IntArray(handicap)
    var i = 0
    fun add(x: Int, y: Int) { stones[i++] = y * size + x }
    add(high, low)
    add(low, high)
    if (handicap >= 3) add(high, high)
    if (handicap >= 4) add(low, low)
    if (handicap >= 6) {
        add(low, mid)
        add(high, mid)
    }
    if (handicap >= 8) {
        add(mid, low)
        add(mid, high)
    }
    if (handicap >= 5 && handicap % 2 == 1) add(mid, mid)
    return stones
}

class Game(val size: Int, val handicap: Int = 0, setup: IntArray? = null,
           private val whiteFirst: Boolean = handicap != 0) {
    init {
        require(size == 9 || size == 13 || size == 19)
    }

    private val neighbors = Array(size * size) { p ->
        val x = p % size
        val y = p / size
        val width = if (x == 0 || x == size - 1) 1 else 2
        val height = if (y == 0 || y == size - 1) 1 else 2
        IntArray(width + height).also {
            var i = 0
            if (x > 0) it[i++] = p - 1
            if (x < size - 1) it[i++] = p + 1
            if (y > 0) it[i++] = p - size
            if (y < size - 1) it[i] = p + size
        }
    }

    // Positions are immutable once played. A pass reuses the previous position.
    private class Position(val stones: IntArray, val taken: Int) {
        val hash = stones.contentHashCode()
    }

    private val positions = mutableListOf(Position(setup?.copyOf() ?: IntArray(size * size).also { stones ->
        if (handicap != 0) for (point in handicapStones(size, handicap)) stones[point] = BLACK
    }, 0))
    private val played = mutableListOf<Int>()
    val board: IntArray get() = positions.last().stones
    val turn: Int get() = colorAt(if (whiteFirst) 2 else 0, played.size)
    val komi: Double get() = komiFor(handicap)
    val moves: List<Int> get() = played
    val ended: Boolean get() = played.size >= 2 && played.last() == PASS && played[played.size - 2] == PASS
    val captures = IntArray(3)

    // Reuse the queue, liberty list and visit stamps across scans of a position.
    private inner class Scan {
        val points = IntArray(board.size)
        val liberties = IntArray(board.size)
        private val visited = IntArray(board.size)
        private var stamp = 0
        var count = 0
        var libertyCount = 0
        var border = 0

        fun fill(stones: IntArray, start: Int) {
            val color = stones[start]
            visited[start] = ++stamp
            points[0] = start
            count = 1
            libertyCount = 0
            border = 0
            var i = 0
            while (i < count) {
                for (n in neighbors[points[i++]]) {
                    if (visited[n] == stamp) continue
                    visited[n] = stamp
                    when (stones[n]) {
                        color -> points[count++] = n
                        0 -> liberties[libertyCount++] = n
                        else -> border = border or stones[n]
                    }
                }
            }
        }

        // Only the trial board changes. On success the last scan describes our new chain.
        fun place(trial: IntArray, point: Int, color: Int = turn, earlier: IntArray? = null): Int {
            trial[point] = color
            var taken = 0
            for (n in neighbors[point]) {
                if (trial[n] != 3 - color) continue
                fill(trial, n)
                if (libertyCount != 0) continue
                taken += count
                for (i in 0 until count) trial[points[i]] = 0
            }
            fill(trial, point)
            if (libertyCount == 0) return -1
            // Positional superko: the hash is only a filter; compare the actual boards.
            val hash = trial.contentHashCode()
            if (positions.any { it.hash == hash && it.stones.contentEquals(trial) }) return -1
            if (earlier != null && earlier.contentEquals(trial)) return -1
            return taken
        }
    }

    fun play(point: Int): Boolean {
        if (ended) return false
        if (point == PASS) {
            positions.add(positions.last())
        } else {
            if (point !in board.indices || board[point] != 0) return false
            val trial = board.copyOf()
            val taken = Scan().place(trial, point)
            if (taken < 0) return false
            captures[turn] += taken
            positions.add(Position(trial, taken))
        }
        played.add(point)
        return true
    }

    fun undo(): Boolean {
        if (played.isEmpty()) return false
        val point = played.removeAt(played.lastIndex)
        val position = positions.removeAt(positions.lastIndex)
        if (point != PASS) captures[turn] -= position.taken
        return true
    }

    fun group(point: Int): IntArray {
        if (point !in board.indices || board[point] == 0) return IntArray(0)
        val scan = Scan()
        scan.fill(board, point)
        return scan.points.copyOf(scan.count)
    }

    internal fun liberties(point: Int): IntArray {
        if (point !in board.indices || board[point] == 0) return IntArray(0)
        val scan = Scan()
        scan.fill(board, point)
        return scan.liberties.copyOf(scan.libertyCount)
    }

    fun score(dead: Set<Int>): Score {
        val stones = if (dead.isEmpty()) board else board.copyOf().also { copy ->
            for (point in dead) copy[point] = 0
        }
        val territory = IntArray(stones.size)
        val seen = BooleanArray(stones.size)
        val area = IntArray(3)
        val scan = Scan()
        for (p in stones.indices) {
            if (stones[p] != 0) {
                area[stones[p]]++
            } else if (!seen[p]) {
                scan.fill(stones, p)
                val owner = if (scan.border == BLACK || scan.border == WHITE) scan.border else 0
                area[owner] += scan.count
                for (i in 0 until scan.count) {
                    val point = scan.points[i]
                    seen[point] = true
                    territory[point] = owner
                }
            }
        }
        return Score(area[BLACK], area[WHITE] + komi, territory)
    }

    private class Chain(val stones: IntArray, val liberties: IntArray)

    private fun chains(scan: Scan): Array<Chain?> {
        val result = arrayOfNulls<Chain>(board.size)
        for (p in board.indices) {
            if (board[p] == 0 || result[p] != null) continue
            scan.fill(board, p)
            val chain = Chain(scan.points.copyOf(scan.count), scan.liberties.copyOf(scan.libertyCount))
            for (stone in chain.stones) result[stone] = chain
        }
        return result
    }

    // Suggest only isolated chains in small enemy pockets. Leave open fights,
    // possible connections, two-eye shapes and shared-liberty races for review.
    fun estimateDead(): Set<Int> {
        val scan = Scan()
        val at = chains(scan)
        val dead = mutableSetOf<Int>()
        val pocket = mutableSetOf<Int>()
        val wall = mutableSetOf<Chain>()
        candidate@ for (p in board.indices) {
            val chain = at[p] ?: continue
            if (chain.stones[0] != p || chain.liberties.size > 5) continue
            pocket.clear()
            wall.clear()
            for (liberty in chain.liberties) {
                if (liberty in pocket) continue
                scan.fill(board, liberty)
                if (pocket.size + scan.count > 5) continue@candidate
                for (i in 0 until scan.count) pocket.add(scan.points[i])
            }
            for (stone in chain.stones) {
                for (n in neighbors[stone]) {
                    if (board[n] == 3 - board[p]) wall.add(at[n]!!)
                }
            }
            var possibleEyes = 0
            for (empty in pocket) {
                var touchesEnemy = false
                for (n in neighbors[empty]) {
                    val other = at[n] ?: continue
                    if (other === chain) continue
                    if (board[n] == board[p]) continue@candidate
                    touchesEnemy = true
                    wall.add(other)
                }
                if (!touchesEnemy && ++possibleEyes >= 2) continue@candidate
            }
            // Each enclosing chain must have breathing room independent of this fight.
            if (wall.isEmpty() || wall.any { side -> side.liberties.count { it !in pocket } < 2 }) continue
            for (stone in chain.stones) dead.add(stone)
        }
        return dead
    }

    // Search the strongest first moves, then all immediate captures and atari escapes.
    // A quiet reply is represented by leaving the position unchanged.
    private inner class TacticalSearch(private val scan: Scan) {
        private val candidates = IntArray(12)
        private val ranks = IntArray(candidates.size)
        private val bonuses = IntArray(candidates.size)
        private var count = 0
        private val replies = IntArray(board.size)
        private val capturePoints = IntArray(board.size)
        private val seen = BooleanArray(board.size)
        private val replyBoard = IntArray(board.size)
        private val captureBoard = IntArray(board.size)

        fun consider(point: Int, rank: Int, bonus: Int) {
            if (rank <= 0) return
            var index = count
            while (index > 0 && rank > ranks[index - 1]) index--
            if (index == candidates.size) return
            for (i in minOf(count, candidates.lastIndex) downTo index + 1) {
                candidates[i] = candidates[i - 1]
                ranks[i] = ranks[i - 1]
                bonuses[i] = bonuses[i - 1]
            }
            candidates[index] = point
            ranks[index] = rank
            bonuses[index] = bonus
            if (count < candidates.size) count++
        }

        private fun ataris(stones: IntArray, points: IntArray, color: Int? = null): Int {
            seen.fill(false)
            var found = 0
            for (p in stones.indices) {
                val stone = stones[p]
                if (stone == 0 || seen[p] || (color != null && stone != color)) continue
                scan.fill(stones, p)
                for (i in 0 until scan.count) seen[scan.points[i]] = true
                if (scan.libertyCount != 1) continue
                val liberty = scan.liberties[0]
                if (seen[liberty]) continue
                seen[liberty] = true
                points[found++] = liberty
            }
            return found
        }

        private fun finalCapture(stones: IntArray, color: Int, earlier: IntArray?): Int {
            var best = 0
            val count = ataris(stones, capturePoints, 3 - color)
            for (i in 0 until count) {
                stones.copyInto(captureBoard)
                best = maxOf(best, scan.place(captureBoard, capturePoints[i], color, earlier))
            }
            return best
        }

        // Six plies including the root move; three local replies plus a quiet move at each ply.
        private val deepBoards by lazy { Array(5) { IntArray(board.size) } }
        private val deepPoints by lazy { Array(5) { IntArray(board.size) } }
        private val deepRanks by lazy { Array(5) { IntArray(3) } }
        private val deepMoves by lazy { Array(5) { IntArray(3) } }
        private val path by lazy { arrayOfNulls<IntArray>(5) }

        private fun continuation(stones: IntArray, color: Int, ply: Int, cutoff: Int): Int {
            if (ply == 5) return 0
            path[ply] = stones
            val trial = deepBoards[ply]
            val points = deepPoints[ply]
            val ranks = deepRanks[ply]
            val moves = deepMoves[ply]
            var count = 0
            val choices = ataris(stones, points)
            for (i in 0 until choices) {
                stones.copyInto(trial)
                val taken = scan.place(trial, points[i], color)
                if (taken < 0 || (0..ply).any { path[it]!!.contentEquals(trial) }) continue
                val rank = taken * 100 + scan.libertyCount
                var slot = count
                while (slot > 0 && rank > ranks[slot - 1]) slot--
                if (slot == moves.size) continue
                for (j in minOf(count, moves.lastIndex) downTo slot + 1) {
                    moves[j] = moves[j - 1]
                    ranks[j] = ranks[j - 1]
                }
                moves[slot] = points[i]
                ranks[slot] = rank
                if (count < moves.size) count++
            }
            var best = -continuation(stones, 3 - color, ply + 1, Int.MAX_VALUE)
            for (i in 0 until count) {
                if (best >= cutoff) break
                stones.copyInto(trial)
                val taken = scan.place(trial, moves[i], color)
                best = maxOf(best, taken - continuation(trial, 3 - color, ply + 1, taken - best))
            }
            return best
        }

        fun choose(trial: IntArray, deep: Boolean): Int {
            val color = turn
            var best = PASS
            var bestValue = Int.MIN_VALUE
            for (i in 0 until count) {
                val point = candidates[i]
                board.copyInto(trial)
                val taken = scan.place(trial, point)
                if (deep) {
                    val value = 100 * (taken - continuation(trial, 3 - color, 0, Int.MAX_VALUE)) + bonuses[i]
                    if (value > bestValue) {
                        best = point
                        bestValue = value
                    }
                    continue
                }
                var worst = taken + finalCapture(trial, color, null)
                if (100 * worst + bonuses[i] <= bestValue) continue
                val replyCount = ataris(trial, replies)
                for (j in 0 until replyCount) {
                    trial.copyInto(replyBoard)
                    val lost = scan.place(replyBoard, replies[j], 3 - color)
                    if (lost < 0) continue
                    // Only the first simulated position can repeat: the final stone
                    // is placed on a point that is empty in the immediate reply.
                    worst = minOf(worst, taken - lost + finalCapture(replyBoard, color, trial))
                    if (100 * worst + bonuses[i] <= bestValue) break
                }
                val value = 100 * worst + bonuses[i]
                if (value > bestValue) {
                    best = point
                    bestValue = value
                }
            }
            return best
        }
    }

    fun chooseMove(level: Int): Int {
        if (ended || (level == 0 && played.lastOrNull() == PASS)) return PASS
        val scan = Scan()
        val at = if (level == 0) null else chains(scan)
        val search = if (level >= 2) TacticalSearch(scan) else null
        val adjacent = arrayOfNulls<Chain>(4)
        val trial = IntArray(board.size)
        var best = PASS
        var bestValue = 0
        for (p in board.indices) {
            if (board[p] != 0) continue
            board.copyInto(trial)
            val taken = scan.place(trial, p)
            if (taken < 0) continue
            val near = neighbors[p]
            if (near.all { board[it] == turn }) continue
            val x = minOf(p % size, size - 1 - p % size)
            val y = minOf(p / size, size - 1 - p / size)
            val edge = minOf(x, y)
            val selfAtari = scan.libertyCount == 1
            val value = if (at == null) {
                // Beginner plays by shape and chance, without seeking captures or rescues.
                Random.nextInt(24) + minOf(edge, 2) * 3 - if (selfAtari) 8 else 0
            } else {
                if (selfAtari && taken == 0) continue
                var saved = 0
                var threatened = 0
                var friends = 0
                var groups = 0
                for (n in near) {
                    val chain = at[n] ?: continue
                    if ((0 until groups).any { adjacent[it] === chain }) continue
                    adjacent[groups++] = chain
                    if (board[n] == turn) {
                        friends++
                        if (chain.liberties.size == 1 && !selfAtari) saved += chain.stones.size
                    } else if (chain.liberties.size == 2) {
                        threatened += chain.stones.size
                    }
                }
                val line = if (size == 9) 2 else 3
                val shape = 8 - abs(x - line) - abs(y - line) + minOf(scan.libertyCount, 4)
                if (search == null) {
                    shape + Random.nextInt(28) + 16 * taken + 8 * saved
                } else {
                    // Order candidates by the one-move heuristic; score actual losses in the search.
                    val lost = if (selfAtari && (scan.count > 1 || taken > 1)) scan.count else 0
                    val bonus = shape + Random.nextInt(4) +
                        6 * minOf(threatened, 5) + 5 * maxOf(0, friends - 1)
                    search.consider(p, bonus + 100 * (taken - lost) + 75 * saved, bonus)
                    continue
                }
            }
            if (value > bestValue) {
                bestValue = value
                best = p
            }
        }
        return search?.choose(trial, deep = level == 3) ?: best
    }
}
