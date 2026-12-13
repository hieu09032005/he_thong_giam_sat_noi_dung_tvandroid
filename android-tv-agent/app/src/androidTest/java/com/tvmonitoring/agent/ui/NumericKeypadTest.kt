package com.tvmonitoring.agent.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.tvmonitoring.agent.ui.component.NumericKeypad
import com.tvmonitoring.agent.ui.screen.ApplicationAction
import com.tvmonitoring.agent.ui.theme.TVMonitoringAgentTheme
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class NumericKeypadTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadStaysInsideEachRowAndExitsAtTheLeftEdge() {
        showKeypad(submitEnabled = true)
        move("1", Key.DirectionRight, "2")
        move("2", Key.DirectionRight, "3")
        move("3", Key.DirectionLeft, "2")
        move("2", Key.DirectionLeft, "1")
        move("1", Key.DirectionDown, "4")
        move("4", Key.DirectionRight, "5")
        move("5", Key.DirectionRight, "6")
        move("6", Key.DirectionLeft, "5")
        move("5", Key.DirectionLeft, "4")
        move("4", Key.DirectionDown, "7")
        move("7", Key.DirectionRight, "8")
        move("8", Key.DirectionRight, "9")
        move("9", Key.DirectionLeft, "8")
        move("8", Key.DirectionLeft, "7")
        move("7", Key.DirectionDown, "Erase")
        move("Erase", Key.DirectionRight, "0")
        move("0", Key.DirectionRight, "Done")
        move("Done", Key.DirectionUp, "9")
        move("9", Key.DirectionDown, "Done")
        move("Done", Key.DirectionLeft, "0")
        move("0", Key.DirectionLeft, "Erase")
        move("Erase", Key.DirectionLeft, "Policies")
        move("Policies", Key.DirectionRight, "1")
    }

    @Test fun invalidInputDisablesSubmit() {
        showKeypad(submitEnabled = false)
        compose.onNodeWithText("Done").assertIsNotEnabled()
        move("1", Key.DirectionDown, "4")
    }

    private fun showKeypad(submitEnabled: Boolean) {
        compose.setContent {
            val first = remember { FocusRequester() }
            val sidebar = remember { FocusRequester() }
            TVMonitoringAgentTheme {
                Row {
                    ApplicationAction("Policies", {}, Modifier.focusRequester(sidebar).focusProperties { right = first })
                    NumericKeypad(
                        "Done", submitEnabled, {}, {}, {}, first,
                        modifier = Modifier.width(300.dp), leftEdge = sidebar,
                    )
                }
            }
            LaunchedEffect(Unit) { first.requestFocus() }
        }
    }

    private fun move(from: String, key: Key, to: String) {
        compose.onNodeWithText(from).assertIsFocused().performKeyInput { pressKey(key) }
        compose.onNodeWithText(to).assertIsFocused()
    }
}
