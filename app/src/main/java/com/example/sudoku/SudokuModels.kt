package com.example.sudoku

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class SudokuDifficulty(
    val labelPl: String,
    val emptyCells: Int,
    val baseScore: Int,
    val maxTimeBonus: Int,
    val targetBonusSeconds: Int,
    val maxBonusWindowSeconds: Int
) {
    EASY(
        labelPl = "Łatwy",
        emptyCells = 34,
        baseScore = 100,
        maxTimeBonus = 100,
        targetBonusSeconds = 180,
        maxBonusWindowSeconds = 900
    ),
    MEDIUM(
        labelPl = "Średni",
        emptyCells = 44,
        baseScore = 250,
        maxTimeBonus = 200,
        targetBonusSeconds = 300,
        maxBonusWindowSeconds = 1500
    ),
    HARD(
        labelPl = "Trudny",
        emptyCells = 52,
        baseScore = 500,
        maxTimeBonus = 350,
        targetBonusSeconds = 480,
        maxBonusWindowSeconds = 2400
    )
}

enum class SudokuInputMode(val labelPl: String, val shortLabelPl: String) {
    CELL_FIRST("Komórka → Cyfra", "Komórka"),
    DIGIT_FIRST("Cyfra → Komórka", "Cyfra")
}

enum class SudokuTab(val labelPl: String) {
    GAME("Gra"),
    RANKING("Ranking")
}

enum class RankingFilter(val labelPl: String) {
    OVERALL("Ogólny"),
    EASY("Łatwy"),
    MEDIUM("Średni"),
    HARD("Trudny")
}

@Keep
@IgnoreExtraProperties
data class SudokuRankingEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Gracz ZSME",
    val photoUrl: String? = null,
    val totalScore: Long = 0L,
    val gamesWon: Long = 0L,
    val easyWins: Long = 0L,
    val mediumWins: Long = 0L,
    val hardWins: Long = 0L,
    val bestEasySeconds: Long? = null,
    val bestMediumSeconds: Long? = null,
    val bestHardSeconds: Long? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class SudokuCell(
    val row: Int,
    val col: Int,
    val value: Int = 0,
    val isGiven: Boolean = false,
    val notes: Set<Int> = emptySet(),
    val isConflict: Boolean = false
)

data class SudokuPuzzle(
    val difficulty: SudokuDifficulty,
    val givens: List<Int>,
    val solution: List<Int>
) {
    init {
        require(givens.size == 81) { "givens must have 81 entries" }
        require(solution.size == 81) { "solution must have 81 entries" }
    }
}

data class SudokuWinSummary(
    val difficulty: SudokuDifficulty,
    val elapsedSeconds: Int,
    val mistakes: Int,
    val scoreEarned: Int,
    val savedToRanking: Boolean = false
)

sealed interface RankingUiState {
    data object Loading : RankingUiState
    data class Success(val entries: List<SudokuRankingEntry>) : RankingUiState
    data class Error(val message: String) : RankingUiState
}
