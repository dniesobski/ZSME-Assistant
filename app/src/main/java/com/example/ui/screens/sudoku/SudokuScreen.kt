package com.example.ui.screens.sudoku

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.sudoku.SudokuCell
import com.example.sudoku.SudokuDifficulty
import com.example.sudoku.SudokuEngine
import com.example.sudoku.SudokuInputMode
import com.example.sudoku.SudokuRankingRepository
import com.example.sudoku.SudokuTab
import com.example.sudoku.SudokuWinSummary
import com.example.sudoku.attemptAutoSignIn
import com.example.sudoku.ensureFirebaseInitialized
import com.example.sudoku.onGoogleSignInClicked
import com.example.sudoku.signOutGoogle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth

@Composable
fun SudokuScreen(
    gameViewModel: SudokuGameViewModel,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialManager = remember(context) {
        runCatching { CredentialManager.create(context) }.getOrNull()
    }
    val isFirebaseReady = remember(context) { ensureFirebaseInitialized(context) }

    var currentUser by remember(isFirebaseReady) {
        mutableStateOf<FirebaseUser?>(
            if (isFirebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null
        )
    }
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var attemptedSilentSignIn by remember { mutableStateOf(false) }

    DisposableEffect(isFirebaseReady) {
        if (!isFirebaseReady) {
            return@DisposableEffect onDispose {}
        }
        val auth = runCatching { Firebase.auth }.getOrNull()
            ?: return@DisposableEffect onDispose {}
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { runCatching { auth.removeAuthStateListener(listener) } }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> gameViewModel.pauseTimer()
                Lifecycle.Event.ON_RESUME -> gameViewModel.resumeTimerIfActive()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Gentle silent auto sign-in once when user opens Ranking tab
    LaunchedEffect(gameState.activeTab, isFirebaseReady) {
        if (isFirebaseReady &&
            credentialManager != null &&
            gameState.activeTab == SudokuTab.RANKING &&
            currentUser == null &&
            !attemptedSilentSignIn
        ) {
            attemptedSilentSignIn = true
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = {
                    currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                },
                onUnauthenticated = {}
            )
        }
    }

    val startInteractiveSignIn = {
        if (!isFirebaseReady) {
            authError = "Ranking wymaga skonfigurowanego połączenia z Firebase."
        } else if (credentialManager == null) {
            authError = "Logowanie Google nie jest dostępne na tym urządzeniu."
        } else {
            isSigningIn = true
            authError = null
            onGoogleSignInClicked(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = {
                    isSigningIn = false
                    currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
                },
                onAuthError = { msg ->
                    isSigningIn = false
                    authError = msg
                },
                onAuthCancelled = { diagnostic ->
                    isSigningIn = false
                    authError = diagnostic
                }
            )
        }
    }

    val activeUid = currentUser?.uid
    val rankingViewModel: SudokuRankingViewModel? = if (isFirebaseReady && !activeUid.isNullOrBlank()) {
        val repo = remember(activeUid, context.applicationContext) {
            runCatching { SudokuRankingRepository(context.applicationContext) }.getOrNull()
        }
        if (repo != null) {
            key(activeUid) {
                val factory = remember(activeUid, repo) {
                    viewModelFactory {
                        addInitializer(SudokuRankingViewModel::class) {
                            SudokuRankingViewModel(
                                repository = repo,
                                currentUserId = activeUid
                            )
                        }
                    }
                }
                viewModel<SudokuRankingViewModel>(key = activeUid, factory = factory)
            }
        } else {
            null
        }
    } else {
        null
    }

    // Automatically submit pending win once signed in
    val pendingWin = gameState.pendingWinToSubmit
    LaunchedEffect(pendingWin, rankingViewModel) {
        if (pendingWin != null && rankingViewModel != null) {
            rankingViewModel.submitWin(pendingWin) {
                gameViewModel.markPendingWinSaved()
            }
        }
    }

    if (rankingViewModel != null) {
        val statusMsg by rankingViewModel.statusMessage.collectAsStateWithLifecycle()
        LaunchedEffect(statusMsg) {
            if (!statusMsg.isNullOrBlank()) {
                onShowSnackbar(statusMsg!!)
                rankingViewModel.consumeStatusMessage()
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: title + Game/Ranking switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.GridOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "Sudoku",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.width(208.dp)
                ) {
                    SudokuTab.entries.forEachIndexed { idx, tab ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = idx,
                                count = SudokuTab.entries.size
                            ),
                            selected = gameState.activeTab == tab,
                            onClick = { gameViewModel.selectTab(tab) },
                            icon = {
                                SegmentedButtonDefaults.Icon(active = gameState.activeTab == tab) {
                                    Icon(
                                        imageVector = if (tab == SudokuTab.GAME) Icons.Filled.GridOn else Icons.Filled.Leaderboard,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = tab.labelPl,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("sudoku_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            if (gameState.activeTab == SudokuTab.GAME) {
                SudokuGameContent(
                    state = gameState,
                    onSelectDifficulty = { gameViewModel.startNewGame(it) },
                    onSelectInputMode = gameViewModel::setInputMode,
                    onCellTapped = gameViewModel::onCellTapped,
                    onDigitTapped = gameViewModel::onDigitTapped,
                    onTogglePencil = gameViewModel::togglePencilMode,
                    onEraserTapped = gameViewModel::onEraserTapped,
                    onUndo = gameViewModel::undo,
                    onNewGame = { gameViewModel.startNewGame(gameState.difficulty) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                when {
                    !isFirebaseReady -> {
                        SudokuRankingUnavailableCard()
                    }
                    currentUser == null -> {
                        SudokuAuthGateCard(
                            isLoading = isSigningIn,
                            errorMessage = authError,
                            onSignInClick = startInteractiveSignIn
                        )
                    }
                    rankingViewModel == null -> {
                        SudokuRankingUnavailableCard()
                    }
                    else -> {
                        SudokuRankingContent(
                            rankingViewModel = rankingViewModel,
                            fallbackDisplayName = currentUser?.displayName.orEmpty(),
                            onSignOut = {
                                signOutGoogle(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = { currentUser = null }
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    val winSummary = gameState.winSummary
    if (winSummary != null) {
        SudokuWinDialog(
            summary = winSummary,
            isSignedIn = currentUser != null,
            onSignInAndSave = startInteractiveSignIn,
            onViewRanking = {
                gameViewModel.dismissWinDialog()
                gameViewModel.selectTab(SudokuTab.RANKING)
            },
            onPlayAgain = {
                gameViewModel.startNewGame(winSummary.difficulty)
            },
            onDismiss = gameViewModel::dismissWinDialog
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SudokuGameContent(
    state: SudokuGameUiState,
    onSelectDifficulty: (SudokuDifficulty) -> Unit,
    onSelectInputMode: (SudokuInputMode) -> Unit,
    onCellTapped: (Int) -> Unit,
    onDigitTapped: (Int) -> Unit,
    onTogglePencil: () -> Unit,
    onEraserTapped: () -> Unit,
    onUndo: () -> Unit,
    onNewGame: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Difficulty selector + Timer/Mistakes strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.weight(1f)
            ) {
                SudokuDifficulty.entries.forEachIndexed { idx, diff ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = SudokuDifficulty.entries.size
                        ),
                        selected = state.difficulty == diff,
                        onClick = { onSelectDifficulty(diff) },
                        label = {
                            Text(
                                text = diff.labelPl,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.testTag("sudoku_diff_${diff.name.lowercase()}")
                    )
                }
            }
        }

        // Status chips: Timer, Mistakes, and Input Mode switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = "Czas gry",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = SudokuEngine.formatDuration(state.elapsedSeconds),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("sudoku_timer")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (state.mistakes > 0) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = "Błędy: ${state.mistakes}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.mistakes > 0) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("sudoku_mistakes")
                    )
                }
            }

            // Compact input mode toggle
            Surface(
                onClick = {
                    val next = if (state.inputMode == SudokuInputMode.CELL_FIRST) {
                        SudokuInputMode.DIGIT_FIRST
                    } else {
                        SudokuInputMode.CELL_FIRST
                    }
                    onSelectInputMode(next)
                },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("sudoku_input_mode_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = state.inputMode.labelPl,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }
        }

        // 9x9 Sudoku Board
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val boardSize = maxWidth.coerceAtMost(460.dp)
            if (state.isGenerating || state.cells.size != SudokuEngine.CELL_COUNT) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .size(boardSize)
                        .aspectRatio(1f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Generowanie planszy (${state.difficulty.labelPl})...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                val isDigitFirstBrush = state.inputMode == SudokuInputMode.DIGIT_FIRST && !state.isEraserActive
                SudokuBoardGrid(
                    cells = state.cells,
                    selectedCellIndex = state.selectedCellIndex,
                    activeDigitHighlight = if (isDigitFirstBrush) {
                        state.selectedDigit
                    } else {
                        state.selectedCellIndex?.let { state.cells.getOrNull(it)?.value }?.takeIf { it in 1..9 }
                    },
                    highlightPencilNotes = isDigitFirstBrush,
                    onCellTapped = onCellTapped,
                    modifier = Modifier.size(boardSize)
                )
            }
        }

        // Action tools: Undo, Eraser, Pencil (with clear ON/OFF state), New Game
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolButton(
                icon = Icons.AutoMirrored.Filled.Undo,
                label = "Cofnij",
                active = false,
                enabled = state.canUndo && !state.isGenerating && !state.isSolved,
                onClick = onUndo,
                testTag = "sudoku_undo_button",
                modifier = Modifier.weight(1f)
            )
            ToolButton(
                icon = Icons.Filled.Backspace,
                label = "Gumka",
                active = state.inputMode == SudokuInputMode.DIGIT_FIRST && state.isEraserActive,
                enabled = !state.isGenerating && !state.isSolved,
                onClick = onEraserTapped,
                testTag = "sudoku_eraser_button",
                modifier = Modifier.weight(1f)
            )
            ToolButton(
                icon = Icons.Filled.Edit,
                label = if (state.isPencilMode) "Ołówek: WŁ" else "Ołówek: WYŁ",
                active = state.isPencilMode,
                enabled = !state.isGenerating && !state.isSolved,
                onClick = onTogglePencil,
                testTag = "sudoku_pencil_button",
                modifier = Modifier.weight(1.25f)
            )
            ToolButton(
                icon = Icons.Filled.Refresh,
                label = "Nowa",
                active = false,
                enabled = !state.isGenerating,
                onClick = onNewGame,
                testTag = "sudoku_new_game_button",
                modifier = Modifier.weight(1f)
            )
        }

        // Digits keypad 1..9
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            for (digit in 1..9) {
                val remaining = state.remainingDigits[digit] ?: 0
                val isCompleted = remaining == 0
                val isActiveBrush = state.inputMode == SudokuInputMode.DIGIT_FIRST &&
                    !state.isEraserActive &&
                    state.selectedDigit == digit

                val bgColor by animateColorAsState(
                    targetValue = when {
                        isActiveBrush -> MaterialTheme.colorScheme.primary
                        state.isPencilMode -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        isCompleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.surface
                    },
                    label = "digit_bg"
                )
                val fgColor = when {
                    isActiveBrush -> MaterialTheme.colorScheme.onPrimary
                    state.isPencilMode -> MaterialTheme.colorScheme.onTertiaryContainer
                    isCompleted -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.onSurface
                }

                Surface(
                    onClick = { onDigitTapped(digit) },
                    enabled = !state.isGenerating && !state.isSolved,
                    shape = RoundedCornerShape(12.dp),
                    color = bgColor,
                    border = BorderStroke(
                        width = if (isActiveBrush) 2.dp else 1.dp,
                        color = when {
                            isActiveBrush -> MaterialTheme.colorScheme.primary
                            state.isPencilMode -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("sudoku_digit_$digit")
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = digit.toString(),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = fgColor
                        )
                        Text(
                            text = if (isCompleted) "✓" else remaining.toString(),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = fgColor.copy(alpha = if (isActiveBrush) 0.9f else 0.7f)
                        )
                    }
                }
            }
        }

        // Helpful mode indicator line
        val hintText = when {
            state.inputMode == SudokuInputMode.DIGIT_FIRST && state.isEraserActive ->
                "Tryb Cyfra → Komórka • Gumka aktywna: dotknij komórki, aby ją wyczyścić."
            state.inputMode == SudokuInputMode.DIGIT_FIRST && state.isPencilMode ->
                "Tryb Cyfra → Komórka • Ołówek WŁ: dotknij pustych pól, aby dodać/usunąć notatkę (${state.selectedDigit ?: 1})."
            state.inputMode == SudokuInputMode.DIGIT_FIRST ->
                "Tryb Cyfra → Komórka • Aktywna cyfra: ${state.selectedDigit ?: 1}. Dotknij pola, aby ją wpisać."
            state.isPencilMode ->
                "Tryb Komórka → Cyfra • Ołówek WŁ: zaznacz pole i dodaj sugerowaną cyfrę."
            else ->
                "Tryb Komórka → Cyfra • Ołówek WYŁ: zaznacz pole i wpisz docelową cyfrę."
        }
        Text(
            text = hintText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun SudokuBoardGrid(
    cells: List<SudokuCell>,
    selectedCellIndex: Int?,
    activeDigitHighlight: Int?,
    highlightPencilNotes: Boolean,
    onCellTapped: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val gridLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val boxLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, boxLineColor),
        modifier = modifier
            .aspectRatio(1f)
            .testTag("sudoku_board")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            for (r in 0 until 9) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    for (c in 0 until 9) {
                        val idx = SudokuEngine.indexOf(r, c)
                        val cell = cells[idx]
                        val isSelected = idx == selectedCellIndex
                        val isSameUnit = selectedCellIndex != null &&
                            selectedCellIndex != idx &&
                            SudokuEngine.isSameUnit(selectedCellIndex, idx)
                        val isMatchingDigit = activeDigitHighlight != null &&
                            cell.value == activeDigitHighlight
                        val isMatchingNote = highlightPencilNotes &&
                            activeDigitHighlight != null &&
                            cell.value == 0 &&
                            activeDigitHighlight in cell.notes

                        val cellBg = when {
                            cell.isConflict -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
                            highlightPencilNotes && isMatchingDigit ->
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.82f)
                            isMatchingNote ->
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                            isMatchingDigit -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            isSameUnit -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            else -> Color.Transparent
                        }

                        val digitColor = when {
                            cell.isConflict -> MaterialTheme.colorScheme.error
                            cell.isGiven -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.primary
                        }

                        val rightStroke = if (c == 2 || c == 5) 2.dp else 0.7.dp
                        val bottomStroke = if (r == 2 || r == 5) 2.dp else 0.7.dp
                        val rightColor = if (c == 2 || c == 5) boxLineColor else gridLineColor
                        val bottomColor = if (r == 2 || r == 5) boxLineColor else gridLineColor

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(cellBg)
                                .drawBehind {
                                    if (c < 8) {
                                        val w = rightStroke.toPx()
                                        drawLine(
                                            color = rightColor,
                                            start = Offset(size.width - w / 2f, 0f),
                                            end = Offset(size.width - w / 2f, size.height),
                                            strokeWidth = w
                                        )
                                    }
                                    if (r < 8) {
                                        val h = bottomStroke.toPx()
                                        drawLine(
                                            color = bottomColor,
                                            start = Offset(0f, size.height - h / 2f),
                                            end = Offset(size.width, size.height - h / 2f),
                                            strokeWidth = h
                                        )
                                    }
                                }
                                .clickable { onCellTapped(idx) }
                                .testTag("sudoku_cell_${r}_$c")
                        ) {
                            if (cell.value in 1..9) {
                                Text(
                                    text = cell.value.toString(),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 23.sp,
                                    fontWeight = if (cell.isGiven) FontWeight.Bold else FontWeight.SemiBold,
                                    color = digitColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            } else if (cell.notes.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(0.5.dp)
                                ) {
                                    for (nr in 0 until 3) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                        ) {
                                            for (nc in 0 until 3) {
                                                val noteNum = nr * 3 + nc + 1
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight()
                                                ) {
                                                    if (noteNum in cell.notes) {
                                                        val isActiveNote = noteNum == activeDigitHighlight
                                                        Text(
                                                            text = noteNum.toString(),
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            fontSize = 9.5.sp,
                                                            lineHeight = 10.sp,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            fontWeight = if (isActiveNote) {
                                                                FontWeight.ExtraBold
                                                            } else {
                                                                FontWeight.Medium
                                                            },
                                                            color = when {
                                                                isActiveNote && isMatchingNote ->
                                                                    MaterialTheme.colorScheme.onTertiaryContainer
                                                                isActiveNote ->
                                                                    MaterialTheme.colorScheme.primary
                                                                isMatchingNote ->
                                                                    MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.72f)
                                                                else ->
                                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bg = when {
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = if (active) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(52.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SudokuWinDialog(
    summary: SudokuWinSummary,
    isSignedIn: Boolean,
    onSignInAndSave: () -> Unit,
    onViewRanking: () -> Unit,
    onPlayAgain: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.EmojiEvents,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(34.dp)
            )
        },
        title = {
            Text("Gratulacje! Plansza ukończona")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Poziom: ${summary.difficulty.labelPl}\nCzas: ${SudokuEngine.formatDuration(summary.elapsedSeconds)}\nBłędy: ${summary.mistakes}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Zdobyte punkty",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "+${summary.scoreEarned} pkt",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                if (summary.savedToRanking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Wynik zapisano w globalnym rankingu!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (!isSignedIn) {
                    Text(
                        text = "Zaloguj się przez Google, aby zapisać ten wynik i zobaczyć swoją pozycję w rankingu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (!isSignedIn && !summary.savedToRanking) {
                Button(
                    onClick = onSignInAndSave,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Zaloguj i zapisz")
                }
            } else {
                Button(
                    onClick = onViewRanking,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Zobacz ranking")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onPlayAgain,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Nowa gra")
            }
        }
    )
}
