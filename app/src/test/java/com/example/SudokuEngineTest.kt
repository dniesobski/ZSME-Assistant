package com.example

import com.example.sudoku.RankingFilter
import com.example.sudoku.SudokuDifficulty
import com.example.sudoku.SudokuEngine
import com.example.sudoku.SudokuRankingEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SudokuEngineTest {

    @Test
    fun `generatePuzzle produces valid solvable grids for Easy Medium and Hard`() {
        val rng = Random(42)
        for (difficulty in SudokuDifficulty.entries) {
            val puzzle = SudokuEngine.generatePuzzle(difficulty, rng)
            assertEquals(81, puzzle.givens.size)
            assertEquals(81, puzzle.solution.size)
            assertTrue(SudokuEngine.isBoardSolved(puzzle.solution, puzzle.solution))
            val empties = puzzle.givens.count { it == 0 }
            assertEquals(difficulty.emptyCells, empties)
            // Every given must match its solution cell
            for (i in 0 until 81) {
                if (puzzle.givens[i] != 0) {
                    assertEquals(puzzle.solution[i], puzzle.givens[i])
                }
            }
            assertTrue(SudokuEngine.findConflictIndices(puzzle.givens).isEmpty())
        }
    }

    @Test
    fun `findConflictIndices detects row column and box duplicates`() {
        val values = MutableList(81) { 0 }
        values[0] = 5 // row 0, col 0
        values[4] = 5 // row 0, col 4 (same row)
        values[9] = 5 // row 1, col 0 (same col + same box)
        values[10] = 7 // unrelated

        val conflicts = SudokuEngine.findConflictIndices(values)
        assertTrue(0 in conflicts)
        assertTrue(4 in conflicts)
        assertTrue(9 in conflicts)
        assertFalse(10 in conflicts)
    }

    @Test
    fun `calculateScore rewards difficulty speed and penalizes mistakes with floor`() {
        val fastEasy = SudokuEngine.calculateScore(SudokuDifficulty.EASY, elapsedSeconds = 120, mistakes = 0)
        val slowEasy = SudokuEngine.calculateScore(SudokuDifficulty.EASY, elapsedSeconds = 1200, mistakes = 0)
        val fastHard = SudokuEngine.calculateScore(SudokuDifficulty.HARD, elapsedSeconds = 300, mistakes = 0)
        val mistakeHard = SudokuEngine.calculateScore(SudokuDifficulty.HARD, elapsedSeconds = 300, mistakes = 3)
        val hugeMistakes = SudokuEngine.calculateScore(SudokuDifficulty.EASY, elapsedSeconds = 9999, mistakes = 50)

        assertTrue(fastEasy > slowEasy)
        assertTrue(fastHard > fastEasy)
        assertEquals(fastHard - 30, mistakeHard)
        assertEquals(SudokuDifficulty.EASY.baseScore / 2, hugeMistakes)
    }

    @Test
    fun `sortLeaderboard orders overall by score and difficulty tabs by fastest time`() {
        val a = SudokuRankingEntry(
            userId = "a",
            displayName = "Anna",
            totalScore = 500,
            gamesWon = 2,
            easyWins = 1,
            mediumWins = 1,
            bestEasySeconds = 200,
            bestMediumSeconds = 400
        )
        val b = SudokuRankingEntry(
            userId = "b",
            displayName = "Bartek",
            totalScore = 900,
            gamesWon = 3,
            easyWins = 2,
            hardWins = 1,
            bestEasySeconds = 120,
            bestHardSeconds = 510
        )
        val c = SudokuRankingEntry(
            userId = "c",
            displayName = "Celina",
            totalScore = 250,
            gamesWon = 1,
            easyWins = 1,
            bestEasySeconds = 300
        )

        val overall = SudokuEngine.sortLeaderboard(listOf(a, b, c), RankingFilter.OVERALL)
        assertEquals(listOf("b", "a", "c"), overall.map { it.userId })

        val easyBest = SudokuEngine.sortLeaderboard(listOf(a, b, c), RankingFilter.EASY)
        assertEquals(listOf("b", "a", "c"), easyBest.map { it.userId })

        val hardBest = SudokuEngine.sortLeaderboard(listOf(a, b, c), RankingFilter.HARD)
        assertEquals(listOf("b"), hardBest.map { it.userId })
    }
}
