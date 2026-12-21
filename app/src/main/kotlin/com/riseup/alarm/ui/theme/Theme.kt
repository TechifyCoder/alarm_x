/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.riseup.alarm.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext

private fun RiseupColors.toDarkColorScheme(): ColorScheme = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = surfaceHigh,
    onPrimaryContainer = textPrimary,
    secondary = accentAlt,
    onSecondary = onAccent,
    secondaryContainer = surfaceHigh,
    onSecondaryContainer = textPrimary,
    tertiary = success,
    onTertiary = onAccent,
    background = background,
    onBackground = textPrimary,
    surface = surface,
    onSurface = textPrimary,
    surfaceVariant = surfaceHigh,
    onSurfaceVariant = textMuted,
    surfaceContainer = surface,
    surfaceContainerHigh = surfaceHigh,
    outline = outline,
    outlineVariant = outline,
    error = danger,
    onError = onAccent,
)

private fun RiseupColors.toLightColorScheme(): ColorScheme = lightColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = surfaceHigh,
    onPrimaryContainer = textPrimary,
    secondary = accentAlt,
    onSecondary = onAccent,
    secondaryContainer = surfaceHigh,
    onSecondaryContainer = textPrimary,
    tertiary = success,
    onTertiary = onAccent,
    background = background,
    onBackground = textPrimary,
    surface = surface,
    onSurface = textPrimary,
    surfaceVariant = surfaceHigh,
    onSurfaceVariant = textMuted,
    surfaceContainer = surface,
    surfaceContainerHigh = surfaceHigh,
    outline = outline,
    outlineVariant = outline,
    error = danger,
    onError = onAccent,
)

private val DarkColorScheme = RiseupDarkColors.toDarkColorScheme()
private val LightColorScheme = RiseupLightColors.toLightColorScheme()

object RiseupThemeTokens {
    val colors: RiseupColors
        @Composable
        @ReadOnlyComposable
        get() = LocalRiseupColors.current

    val reduceMotion: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReduceMotion.current
}

@Composable
fun RiseupTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val riseupColors = if (darkTheme) RiseupDarkColors else RiseupLightColors
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    CompositionLocalProvider(
        LocalRiseupColors provides riseupColors,
        LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RiseupTypography,
            shapes = RiseupShapes,
            content = content,
        )
    }
}
