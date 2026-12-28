package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.screens.sudoku.SudokuGameViewModel
import com.example.ui.screens.sudoku.SudokuScreen
import com.example.ui.theme.ZsmePlanTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SudokuScreenCrashTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `opening SudokuScreen does not crash even without FirebaseApp initialized`() {
        val vm = SudokuGameViewModel()
        composeRule.setContent {
            ZsmePlanTheme {
                SudokuScreen(
                    gameViewModel = vm,
                    onShowSnackbar = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sudoku_pencil_button").performClick()
        composeRule.onNodeWithTag("sudoku_digit_5").performClick()
        composeRule.onNodeWithTag("sudoku_input_mode_toggle").performClick()
        composeRule.onNodeWithTag("sudoku_eraser_button").performClick()
        composeRule.onNodeWithTag("sudoku_tab_ranking").performClick()
        composeRule.waitForIdle()
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val isFirebaseReady = com.example.sudoku.ensureFirebaseInitialized(context)
        val expectedRankingTag = if (isFirebaseReady) {
            "sudoku_google_sign_in_button"
        } else {
            "sudoku_ranking_unavailable_card"
        }
        composeRule.onNodeWithTag(expectedRankingTag).assertExists()
        composeRule.onNodeWithTag("sudoku_tab_game").performClick()
        composeRule.waitForIdle()
    }
}
