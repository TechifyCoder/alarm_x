package com.riseup.alarm.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.ui.screens.PlaceholderScreen
import com.riseup.alarm.ui.theme.RiseupDarkColors
import com.riseup.alarm.ui.theme.RiseupLightColors
import com.riseup.alarm.ui.theme.RiseupTheme
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class RiseupShellTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun allPlaceholders_at130PercentFontScale_displayWithoutOverflow() {
        val titleResIds = listOf(
            R.string.onboarding_title,
            R.string.title_home,
            R.string.title_new_alarm,
            R.string.title_edit_alarm,
            R.string.title_settings,
        )

        var currentTitleRes by mutableIntStateOf(R.string.title_home)
        var titleText = ""
        var emptyText = ""
        var hasOverflow = false

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = 1.3f,
                ),
            ) {
                RiseupTheme(darkTheme = true) {
                    titleText = stringResource(currentTitleRes)
                    emptyText = stringResource(R.string.placeholder_empty)
                    Box(modifier = Modifier.width(360.dp)) {
                        PlaceholderScreen(title = titleText)
                    }
                }
            }
        }

        titleResIds.forEach { resId ->
            composeTestRule.runOnIdle { currentTitleRes = resId }
            composeTestRule.waitForIdle()
            val titleNode = composeTestRule.onNodeWithText(titleText)
            val emptyNode = composeTestRule.onNodeWithText(emptyText)
            titleNode.assertIsDisplayed()
            emptyNode.assertIsDisplayed()
            listOf(titleNode, emptyNode).forEach { node ->
                val results = mutableListOf<TextLayoutResult>()
                node.fetchSemanticsNode().config.getOrNull(
                    SemanticsActions.GetTextLayoutResult,
                )?.action?.invoke(results)
                if (results.any { it.hasVisualOverflow }) {
                    hasOverflow = true
                }
            }
        }
        assertFalse("Detected visual overflow at 130% font scale", hasOverflow)
    }

    @Test
    fun darkAndLightTheme_switchBackgroundAndSurfaceTokens() {
        var darkBackground = RiseupDarkColors.background
        var lightBackground = RiseupLightColors.background
        var darkSurface = RiseupDarkColors.surface
        var lightSurface = RiseupLightColors.surface

        composeTestRule.setContent {
            RiseupTheme(darkTheme = true) {
                darkBackground = RiseupThemeTokens.colors.background
                darkSurface = RiseupThemeTokens.colors.surface
            }
            RiseupTheme(darkTheme = false) {
                lightBackground = RiseupThemeTokens.colors.background
                lightSurface = RiseupThemeTokens.colors.surface
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(RiseupDarkColors.background, darkBackground)
        assertEquals(RiseupDarkColors.surface, darkSurface)
        assertEquals(RiseupLightColors.background, lightBackground)
        assertEquals(RiseupLightColors.surface, lightSurface)
    }

    @Test
    fun bottomBar_switchesBetweenAlarmsAndSettings() {
        lateinit var alarmsLabel: String
        lateinit var settingsLabel: String
        lateinit var emptyLabel: String

        composeTestRule.setContent {
            alarmsLabel = stringResource(R.string.nav_alarms)
            settingsLabel = stringResource(R.string.nav_settings)
            emptyLabel = stringResource(R.string.placeholder_empty)
            RiseupTheme(darkTheme = true) {
                RiseupNavigation(startRoute = HomeRoute)
            }
        }

        composeTestRule.onNodeWithText(emptyLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText(settingsLabel).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(emptyLabel).assertIsDisplayed()
        composeTestRule.onNodeWithText(alarmsLabel).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(emptyLabel).assertIsDisplayed()
    }
}
