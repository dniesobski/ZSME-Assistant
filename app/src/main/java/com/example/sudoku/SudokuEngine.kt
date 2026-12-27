package com.example.sudoku

import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

object SudokuEngine {

    const val SIZE = 9
    const val CELL_COUNT = 81

    fun indexOf(row: Int, col: Int): Int = row * SIZE + col

    fun rowOf(index: Int): Int = index / SIZE

    fun colOf(index: Int): Int = index % SIZE

    fun generatePuzzle(
        difficulty: SudokuDifficulty,
        random: Random = Random.Default
    ): SudokuPuzzle {
        val solved = IntArray(CELL_COUNT)
        fillDiagonalBoxes(solved, random)
        solveGrid(solved, random)
        val solutionList = solved.toList()

        val puzzle = solved.copyOf()
        val positions = (0 until CELL_COUNT).shuffled(random)
        var removed = 0
        val targetRemoved = difficulty.emptyCells
        var attempts = 0
        val maxAttempts = 160

        for (pos in positions) {
            if (removed >= targetRemoved || attempts >= maxAttempts) break
            attempts++
            val backup = puzzle[pos]
            if (backup == 0) continue
            puzzle[pos] = 0

            val probe = puzzle.copyOf()
            if (countSolutions(probe, limit = 2) == 1) {
                removed++
            } else {
                puzzle[pos] = backup
            }
        }

        // If uniqueness pass stopped slightly short of target on hard, finish symmetrically
        if (removed < targetRemoved) {
            for (pos in positions) {
                if (removed >= targetRemoved) break
                if (puzzle[pos] != 0) {
                    puzzle[pos] = 0
                    removed++
                }
            }
        }

        return SudokuPuzzle(
            difficulty = difficulty,
            givens = puzzle.toList(),
            solution = solutionList
        )
    }

    private fun fillDiagonalBoxes(grid: IntArray, random: Random) {
        for (boxStart in listOf(0, 3, 6)) {
            val nums = (1..9).shuffled(random)
            var idx = 0
            for (r in 0 until 3) {
                for (c in 0 until 3) {
                    grid[indexOf(boxStart + r, boxStart + c)] = nums[idx++]
                }
            }
        }
    }

    fun solveGrid(grid: IntArray, random: Random = Random.Default): Boolean {
        val emptyIdx = grid.indexOfFirst { it == 0 }
        if (emptyIdx == -1) return true

        val row = rowOf(emptyIdx)
        val col = colOf(emptyIdx)
        val candidates = (1..9).shuffled(random)

        for (num in candidates) {
            if (isValidPlacement(grid, row, col, num)) {
                grid[emptyIdx] = num
                if (solveGrid(grid, random)) return true
                grid[emptyIdx] = 0
            }
        }
        return false
    }

    fun countSolutions(grid: IntArray, limit: Int = 2): Int {
        var bestIdx = -1
        var bestCandidates: IntArray? = null
        var bestCount = 10

        for (i in 0 until CELL_COUNT) {
            if (grid[i] != 0) continue
            val row = rowOf(i)
            val col = colOf(i)
            val cands = IntArray(9)
            var count = 0
            for (num in 1..9) {
                if (isValidPlacement(grid, row, col, num)) {
                    cands[count++] = num
                }
            }
            if (count == 0) return 0
            if (count < bestCount) {
                bestCount = count
                bestIdx = i
                bestCandidates = cands
                if (count == 1) break
            }
        }

        if (bestIdx == -1) return 1

        var total = 0
        val candidates = bestCandidates ?: return 0
        for (k in 0 until bestCount) {
            grid[bestIdx] = candidates[k]
            total += countSolutions(grid, limit - total)
            grid[bestIdx] = 0
            if (total >= limit) return total
        }
        return total
    }

    fun isValidPlacement(grid: IntArray, row: Int, col: Int, num: Int): Boolean {
        val rowStart = row * SIZE
        for (c in 0 until SIZE) {
            if (grid[rowStart + c] == num) return false
        }
        for (r in 0 until SIZE) {
            if (grid[r * SIZE + col] == num) return false
        }
        val boxRow = (row / 3) * 3
        val boxCol = (col / 3) * 3
        for (r in boxRow until boxRow + 3) {
            for (c in boxCol until boxCol + 3) {
                if (grid[indexOf(r, c)] == num) return false
            }
        }
        return true
    }

    fun findConflictIndices(values: List<Int>): Set<Int> {
        val conflicts = mutableSetOf<Int>()
        for (i in 0 until CELL_COUNT) {
            val v = values[i]
            if (v == 0) continue
            val r = rowOf(i)
            val c = colOf(i)

            // Same row
            for (cc in 0 until SIZE) {
                val other = indexOf(r, cc)
                if (other != i && values[other] == v) {
                    conflicts += i
                    conflicts += other
                }
            }
            // Same col
            for (rr in 0 until SIZE) {
                val other = indexOf(rr, c)
                if (other != i && values[other] == v) {
                    conflicts += i
                    conflicts += other
                }
            }
            // Same 3x3 box
            val br = (r / 3) * 3
            val bc = (c / 3) * 3
            for (rr in br until br + 3) {
                for (cc in bc until bc + 3) {
                    val other = indexOf(rr, cc)
                    if (other != i && values[other] == v) {
                        conflicts += i
                        conflicts += other
                    }
                }
            }
        }
        return conflicts
    }

    fun peerIndices(index: Int): Set<Int> {
        val r = rowOf(index)
        val c = colOf(index)
        val br = (r / 3) * 3
        val bc = (c / 3) * 3
        val peers = mutableSetOf<Int>()
        for (k in 0 until SIZE) {
            peers += indexOf(r, k)
            peers += indexOf(k, c)
        }
        for (rr in br until br + 3) {
            for (cc in bc until bc + 3) {
                peers += indexOf(rr, cc)
            }
        }
        peers.remove(index)
        return peers
    }

    fun isSameUnit(a: Int, b: Int): Boolean {
        if (a !in 0 until CELL_COUNT || b !in 0 until CELL_COUNT) return false
        val ra = rowOf(a)
        val ca = colOf(a)
        val rb = rowOf(b)
        val cb = colOf(b)
        return ra == rb || ca == cb || (ra / 3 == rb / 3 && ca / 3 == cb / 3)
    }

    fun isBoardSolved(values: List<Int>, solution: List<Int>): Boolean {
        if (values.size != CELL_COUNT || solution.size != CELL_COUNT) return false
        for (i in 0 until CELL_COUNT) {
            if (values[i] !in 1..9) return false
        }
        if (findConflictIndices(values).isNotEmpty()) return false
        return values == solution || isStructurallySolved(values)
    }

    private fun isStructurallySolved(values: List<Int>): Boolean {
        val target = (1..9).toSet()
        for (r in 0 until SIZE) {
            if ((0 until SIZE).map { values[indexOf(r, it)] }.toSet() != target) return false
        }
        for (c in 0 until SIZE) {
            if ((0 until SIZE).map { values[indexOf(it, c)] }.toSet() != target) return false
        }
        for (br in 0 until 3) {
            for (bc in 0 until 3) {
                val boxSet = mutableSetOf<Int>()
                for (r in br * 3 until br * 3 + 3) {
                    for (c in bc * 3 until bc * 3 + 3) {
                        boxSet += values[indexOf(r, c)]
                    }
                }
                if (boxSet != target) return false
            }
        }
        return true
    }

    fun remainingCounts(values: List<Int>): Map<Int, Int> {
        val counts = IntArray(10)
        for (v in values) {
            if (v in 1..9) counts[v]++
        }
        return (1..9).associateWith { (9 - counts[it]).coerceAtLeast(0) }
    }

    fun calculateScore(
        difficulty: SudokuDifficulty,
        elapsedSeconds: Int,
        mistakes: Int
    ): Int {
        val safeElapsed = elapsedSeconds.coerceAtLeast(0)
        val safeMistakes = mistakes.coerceAtLeast(0)
        val bonus = when {
            safeElapsed <= difficulty.targetBonusSeconds -> difficulty.maxTimeBonus
            safeElapsed >= difficulty.maxBonusWindowSeconds -> 0
            else -> {
                val span = (difficulty.maxBonusWindowSeconds - difficulty.targetBonusSeconds).toDouble()
                val progress = (safeElapsed - difficulty.targetBonusSeconds).toDouble() / span
                (difficulty.maxTimeBonus * (1.0 - progress)).roundToInt().coerceIn(0, difficulty.maxTimeBonus)
            }
        }
        val raw = difficulty.baseScore + bonus - (safeMistakes * 10)
        return raw.coerceAtLeast(difficulty.baseScore / 2)
    }

    fun formatDuration(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val hours = safe / 3600
        val mins = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun sortLeaderboard(
        entries: List<SudokuRankingEntry>,
        filter: RankingFilter
    ): List<SudokuRankingEntry> {
        return when (filter) {
            RankingFilter.OVERALL -> entries.sortedWith(
                compareByDescending<SudokuRankingEntry> { it.totalScore }
                    .thenByDescending { it.gamesWon }
                    .thenBy { it.displayName.lowercase(Locale.getDefault()) }
            )
            RankingFilter.EASY -> entries
                .filter { it.bestEasySeconds != null && it.bestEasySeconds > 0L }
                .sortedWith(
                    compareBy<SudokuRankingEntry> { it.bestEasySeconds ?: Long.MAX_VALUE }
                        .thenByDescending { it.easyWins }
                )
            RankingFilter.MEDIUM -> entries
                .filter { it.bestMediumSeconds != null && it.bestMediumSeconds > 0L }
                .sortedWith(
                    compareBy<SudokuRankingEntry> { it.bestMediumSeconds ?: Long.MAX_VALUE }
                        .thenByDescending { it.mediumWins }
                )
            RankingFilter.HARD -> entries
                .filter { it.bestHardSeconds != null && it.bestHardSeconds > 0L }
                .sortedWith(
                    compareBy<SudokuRankingEntry> { it.bestHardSeconds ?: Long.MAX_VALUE }
                        .thenByDescending { it.hardWins }
                )
        }
    }
}
