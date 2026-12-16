package com.riseup.alarm.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.riseup.alarm.R
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupTheme
import com.riseup.alarm.ui.theme.RiseupThemeTokens

@Composable
fun PlaceholderScreen(
    title: String,
    modifier: Modifier = Modifier,
) {
    val colors = RiseupThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space32),
        verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(width = 1.dp, color = colors.outline),
        ) {
            Text(
                text = stringResource(R.string.placeholder_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textMuted,
                modifier = Modifier.padding(RiseupSpacing.Space24),
            )
        }
    }
}

@Preview(showBackground = true, name = "Dark 100%")
@Composable
private fun PlaceholderDarkPreview() {
    RiseupTheme(darkTheme = true) {
        Surface(color = RiseupThemeTokens.colors.background) {
            PlaceholderScreen(title = stringResource(R.string.title_home))
        }
    }
}

@Preview(showBackground = true, fontScale = 1.3f, name = "Light 130%")
@Composable
private fun PlaceholderLightLargeFontPreview() {
    RiseupTheme(darkTheme = false) {
        Surface(color = RiseupThemeTokens.colors.background) {
            PlaceholderScreen(title = stringResource(R.string.onboarding_title))
        }
    }
}
