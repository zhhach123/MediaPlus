package com.zhhach.mediaplus.ui.theme

import android.os.Build
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.zhhach.mediaplus.BuildConfig

private val DarkColorScheme = darkColorScheme(
    primary = IndigoPrimaryDark,
    secondary = CoralSecondaryDark,
    tertiary = TealTertiaryDark
)

private val LightColorScheme = lightColorScheme(
    primary = IndigoPrimary,
    secondary = CoralSecondary,
    tertiary = TealTertiary
)

@Composable
fun MediaPlusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val isTv = remember(context) { BuildConfig.IS_TV_EDITION || isTelevisionDevice(context) }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val tvFocusIndication = remember(colorScheme.primary, colorScheme.onSurface) {
        TvFocusIndication(
            focusColor = colorScheme.primary,
            pressColor = colorScheme.onSurface
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography
    ) {
        CompositionLocalProvider(
            LocalIsTv provides isTv,
            LocalIndication provides tvFocusIndication,
            content = content
        )
    }
}
