package com.tvmonitoring.agent.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.tvmonitoring.agent.data.applock.LockDecision
import com.tvmonitoring.agent.data.applock.PolicyKey
import com.tvmonitoring.agent.data.applock.RestrictionReason
import com.tvmonitoring.agent.service.UnlockStage
import com.tvmonitoring.agent.ui.screen.ApplicationLockOverlay
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class ApplicationLockContentTest {
    @get:Rule val compose = createComposeRule()

    @Test fun parentUnlockOpensTheSharedKeypadAndCancelReturnsToTheRestriction() {
        val stage = mutableStateOf(UnlockStage.Locked)
        compose.setContent {
            TVMonitoringAgentTheme {
                ApplicationLockOverlay(
                    LockDecision.Restricted(PolicyKey("example.tv", 1, 1), RestrictionReason.DailyLimit, 60_000, 70_000),
                    stage.value, false, null,
                    onParentUnlock = { stage.value = UnlockStage.Pin },
                    onPin = { throw AssertionError("Empty PIN must never be submitted") },
                    onAllow = {},
                    onBack = { stage.value = UnlockStage.Locked },
                    onHome = {},
                )
            }
        }
        compose.onNodeWithText("Application Locked").assertIsDisplayed()
        compose.onNodeWithText("Daily limit: 1m 0s").assertIsDisplayed()
        compose.onNodeWithText("Return Home").assertIsDisplayed()
        compose.onNodeWithText("Parent Unlock").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("1").assertIsFocused()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        compose.onNodeWithText("1").performKeyInput {
            pressKey(Key.DirectionRight)
            repeat(4) { pressKey(Key.DirectionDown) }
        }
        compose.onNodeWithText("Cancel").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Parent Unlock").assertIsFocused()
    }
}
