package com.example.ui.screens.sudoku

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sudoku.RankingFilter
import com.example.sudoku.RankingUiState
import com.example.sudoku.SudokuCell
import com.example.sudoku.SudokuDifficulty
import com.example.sudoku.SudokuEngine
import com.example.sudoku.SudokuInputMode
import com.example.sudoku.SudokuRankingEntry
import com.example.sudoku.SudokuRankingRepository
import com.example.sudoku.SudokuTab
import com.example.sudoku.SudokuWinSummary
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SudokuHistorySnapshot(
    val values: List<Int>,
    val notes: List<Set<Int>>
)

data class SudokuGameUiState(
    val activeTab: SudokuTab = SudokuTab.GAME,
    val difficulty: SudokuDifficulty = SudokuDifficulty.EASY,
    val inputMode: SudokuInputMode = SudokuInputMode.CELL_FIRST,
    val isPencilMode: Boolean = false,
    val isEraserActive: Boolean = false,
    val selectedCellIndex: Int? = null,
    val selectedDigit: Int? = 1,
    val cells: List<SudokuCell> = emptyList(),
    val solution: List<Int> = emptyList(),
    val remainingDigits: Map<Int, Int> = (1..9).associateWith { 9 },
    val elapsedSeconds: Int = 0,
    val mistakes: Int = 0,
    val isGenerating: Boolean = false,
    val isSolved: Boolean = false,
    val canUndo: Boolean = false,
    val winSummary: SudokuWinSummary? = null,
    val pendingWinToSubmit: SudokuWinSummary? = null
)

class SudokuGameViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(SudokuGameUiState(isGenerating = true))
    val uiState: StateFlow<SudokuGameUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var generationJob: Job? = null
    private var history: ArrayDeque<SudokuHistorySnapshot> = ArrayDeque()
    private var givensMask: List<Boolean> = List(SudokuEngine.CELL_COUNT) { false }
    private var currentValues: MutableList<Int> = MutableList(SudokuEngine.CELL_COUNT) { 0 }
    private var currentNotes: MutableList<Set<Int>> = MutableList(SudokuEngine.CELL_COUNT) { emptySet() }

    init {
        startNewGame(SudokuDifficulty.EASY)
    }

    fun selectTab(tab: SudokuTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == SudokuTab.GAME && !_uiState.value.isSolved && !_uiState.value.isGenerating) {
            startTimer()
        } else {
            timerJob?.cancel()
        }
    }

    fun setInputMode(mode: SudokuInputMode) {
        _uiState.update { current ->
            current.copy(
                inputMode = mode,
                isEraserActive = if (mode == SudokuInputMode.CELL_FIRST) false else current.isEraserActive,
                selectedDigit = if (mode == SudokuInputMode.DIGIT_FIRST && current.selectedDigit == null) {
                    1
                } else {
                    current.selectedDigit
                }
            )
        }
    }

    fun togglePencilMode() {
        _uiState.update { current ->
            current.copy(
                isPencilMode = !current.isPencilMode,
                isEraserActive = if (!current.isPencilMode) false else current.isEraserActive
            )
        }
    }

    fun startNewGame(difficulty: SudokuDifficulty = _uiState.value.difficulty) {
        timerJob?.cancel()
        generationJob?.cancel()
        history.clear()

        _uiState.update {
            it.copy(
                difficulty = difficulty,
                isGenerating = true,
                isSolved = false,
                isEraserActive = false,
                selectedCellIndex = null,
                elapsedSeconds = 0,
                mistakes = 0,
                canUndo = false,
                winSummary = null,
                pendingWinToSubmit = null
            )
        }

        generationJob = viewModelScope.launch {
            val puzzle = withContext(Dispatchers.Default) {
                SudokuEngine.generatePuzzle(difficulty)
            }
            givensMask = puzzle.givens.map { it != 0 }
            currentValues = puzzle.givens.toMutableList()
            currentNotes = MutableList(SudokuEngine.CELL_COUNT) { emptySet() }

            val firstEmpty = puzzle.givens.indexOfFirst { it == 0 }.takeIf { it >= 0 }
            val builtCells = buildCells()
            val remaining = SudokuEngine.remainingCounts(currentValues)

            _uiState.update {
                it.copy(
                    difficulty = difficulty,
                    cells = builtCells,
                    solution = puzzle.solution,
                    remainingDigits = remaining,
                    selectedCellIndex = if (it.inputMode == SudokuInputMode.CELL_FIRST) firstEmpty else null,
                    isGenerating = false,
                    isSolved = false,
                    canUndo = false
                )
            }
            if (_uiState.value.activeTab == SudokuTab.GAME) {
                startTimer()
            }
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val state = _uiState.value
                if (!state.isSolved && !state.isGenerating && state.activeTab == SudokuTab.GAME) {
                    _uiState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
                }
            }
        }
    }

    fun onCellTapped(index: Int) {
        val state = _uiState.value
        if (index !in 0 until SudokuEngine.CELL_COUNT || state.isGenerating || state.isSolved) return

        if (state.inputMode == SudokuInputMode.CELL_FIRST) {
            _uiState.update { it.copy(selectedCellIndex = index) }
            return
        }

        // DIGIT_FIRST mode: tapping a cell applies the active eraser or selected digit
        _uiState.update { it.copy(selectedCellIndex = index) }
        if (givensMask[index]) return

        if (state.isEraserActive) {
            eraseCell(index)
        } else {
            val digit = state.selectedDigit ?: return
            applyDigitToCell(index, digit, state.isPencilMode)
        }
    }

    fun onDigitTapped(digit: Int) {
        val state = _uiState.value
        if (digit !in 1..9 || state.isGenerating || state.isSolved) return

        if (state.inputMode == SudokuInputMode.DIGIT_FIRST) {
            _uiState.update {
                it.copy(
                    selectedDigit = digit,
                    isEraserActive = false
                )
            }
            return
        }

        // CELL_FIRST mode: apply digit directly to selected editable cell
        val cellIndex = state.selectedCellIndex ?: return
        if (givensMask[cellIndex]) return
        applyDigitToCell(cellIndex, digit, state.isPencilMode)
    }

    fun onEraserTapped() {
        val state = _uiState.value
        if (state.isGenerating || state.isSolved) return

        if (state.inputMode == SudokuInputMode.DIGIT_FIRST) {
            _uiState.update { it.copy(isEraserActive = !it.isEraserActive) }
            return
        }

        // CELL_FIRST mode: immediately clear selected cell
        val cellIndex = state.selectedCellIndex ?: return
        if (givensMask[cellIndex]) return
        eraseCell(cellIndex)
    }

    fun undo() {
        val state = _uiState.value
        if (state.isGenerating || state.isSolved || history.isEmpty()) return
        val snapshot = history.removeLast()
        currentValues = snapshot.values.toMutableList()
        currentNotes = snapshot.notes.toMutableList()
        _uiState.update {
            it.copy(
                cells = buildCells(),
                remainingDigits = SudokuEngine.remainingCounts(currentValues),
                canUndo = history.isNotEmpty()
            )
        }
    }

    fun dismissWinDialog() {
        _uiState.update { it.copy(winSummary = null) }
    }

    fun markPendingWinSaved() {
        _uiState.update { current ->
            current.copy(
                pendingWinToSubmit = null,
                winSummary = current.winSummary?.copy(savedToRanking = true)
            )
        }
    }

    fun pauseTimer() {
        timerJob?.cancel()
    }

    fun resumeTimerIfActive() {
        val state = _uiState.value
        if (state.activeTab == SudokuTab.GAME && !state.isSolved && !state.isGenerating) {
            startTimer()
        }
    }

    private fun pushHistory() {
        if (history.size >= MAX_HISTORY_SIZE) {
            history.removeFirst()
        }
        history.addLast(
            SudokuHistorySnapshot(
                values = currentValues.toList(),
                notes = currentNotes.map { it.toSet() }
            )
        )
    }

    private fun eraseCell(index: Int) {
        if (currentValues[index] == 0 && currentNotes[index].isEmpty()) return
        pushHistory()
        currentValues[index] = 0
        currentNotes[index] = emptySet()
        _uiState.update {
            it.copy(
                cells = buildCells(),
                remainingDigits = SudokuEngine.remainingCounts(currentValues),
                canUndo = history.isNotEmpty()
            )
        }
    }

    private fun applyDigitToCell(index: Int, digit: Int, pencilMode: Boolean) {
        if (pencilMode) {
            // Only allow pencil notes inside empty cells
            if (currentValues[index] != 0) return
            pushHistory()
            val updatedNotes = currentNotes[index].toMutableSet()
            if (!updatedNotes.add(digit)) {
                updatedNotes.remove(digit)
            }
            currentNotes[index] = updatedNotes
            _uiState.update {
                it.copy(
                    cells = buildCells(),
                    canUndo = history.isNotEmpty()
                )
            }
            return
        }

        // Committed final value (pencil OFF)
        pushHistory()
        val previous = currentValues[index]
        if (previous == digit) {
            // Tapping the same committed digit clears it cleanly
            currentValues[index] = 0
        } else {
            currentValues[index] = digit
            currentNotes[index] = emptySet()
            // Auto-clean matching pencil notes in the same row, column, and 3x3 box
            for (peer in SudokuEngine.peerIndices(index)) {
                if (digit in currentNotes[peer]) {
                    currentNotes[peer] = currentNotes[peer] - digit
                }
            }
        }

        val state = _uiState.value
        val newVal = currentValues[index]
        val isMistake = newVal != 0 &&
            state.solution.size == SudokuEngine.CELL_COUNT &&
            state.solution[index] != newVal
        val nextMistakes = if (isMistake) state.mistakes + 1 else state.mistakes

        val solved = SudokuEngine.isBoardSolved(currentValues, state.solution)
        val builtCells = buildCells()
        val remaining = SudokuEngine.remainingCounts(currentValues)

        if (solved) {
            timerJob?.cancel()
            val scoreEarned = SudokuEngine.calculateScore(
                difficulty = state.difficulty,
                elapsedSeconds = state.elapsedSeconds,
                mistakes = nextMistakes
            )
            val summary = SudokuWinSummary(
                difficulty = state.difficulty,
                elapsedSeconds = state.elapsedSeconds,
                mistakes = nextMistakes,
                scoreEarned = scoreEarned,
                savedToRanking = false
            )
            _uiState.update {
                it.copy(
                    cells = builtCells,
                    remainingDigits = remaining,
                    mistakes = nextMistakes,
                    isSolved = true,
                    canUndo = false,
                    winSummary = summary,
                    pendingWinToSubmit = summary
                )
            }
            history.clear()
        } else {
            _uiState.update {
                it.copy(
                    cells = builtCells,
                    remainingDigits = remaining,
                    mistakes = nextMistakes,
                    canUndo = history.isNotEmpty()
                )
            }
        }
    }

    private fun buildCells(): List<SudokuCell> {
        val conflicts = SudokuEngine.findConflictIndices(currentValues)
        return List(SudokuEngine.CELL_COUNT) { idx ->
            SudokuCell(
                row = SudokuEngine.rowOf(idx),
                col = SudokuEngine.colOf(idx),
                value = currentValues[idx],
                isGiven = givensMask[idx],
                notes = currentNotes[idx],
                isConflict = idx in conflicts
            )
        }
    }

    override fun onCleared() {
        timerJob?.cancel()
        generationJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val MAX_HISTORY_SIZE = 120
    }
}

class SudokuRankingViewModel(
    private val repository: SudokuRankingRepository,
    val currentUserId: String
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(RankingFilter.OVERALL)
    val selectedFilter: StateFlow<RankingFilter> = _selectedFilter.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    val rankingState: StateFlow<RankingUiState> = repository.observeLeaderboard()
        .map<List<SudokuRankingEntry>, RankingUiState> { entries ->
            RankingUiState.Success(entries)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(
                RankingUiState.Error(
                    rootError.message ?: "Nie udało się pobrać rankingu Sudoku."
                )
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = RankingUiState.Loading
        )

    fun selectFilter(filter: RankingFilter) {
        _selectedFilter.value = filter
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }

    fun submitWin(
        summary: SudokuWinSummary,
        onSaved: () -> Unit
    ) {
        if (_isSaving.value) return
        _isSaving.value = true
        viewModelScope.launch {
            val result = repository.recordGameWin(
                difficulty = summary.difficulty,
                elapsedSeconds = summary.elapsedSeconds,
                scoreEarned = summary.scoreEarned
            )
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Wynik +${summary.scoreEarned} pkt zapisany w rankingu!"
                onSaved()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Nie udało się zapisać wyniku."
            }
        }
    }

    fun updateNickname(newName: String, onComplete: () -> Unit) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.length > 40) {
            _statusMessage.value = "Pseudonim musi mieć od 1 do 40 znaków."
            return
        }
        _isSaving.value = true
        viewModelScope.launch {
            val result = repository.updateDisplayName(trimmed)
            _isSaving.value = false
            result.onSuccess {
                _statusMessage.value = "Zaktualizowano pseudonim w rankingu."
                onComplete()
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Nie udało się zapisać pseudonimu."
            }
        }
    }
}
