package com.docnotes.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Teal = Color(0xFF0B6E69)

@Composable
fun DocNotesTheme(mode: com.docnotes.ThemeMode = com.docnotes.ThemeMode.System, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF7FD6CF))
        else -> lightColorScheme(primary = Teal)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun isDark(mode: com.docnotes.ThemeMode): Boolean = when (mode) {
    com.docnotes.ThemeMode.System -> isSystemInDarkTheme()
    com.docnotes.ThemeMode.Light -> false
    com.docnotes.ThemeMode.Dark -> true
}
