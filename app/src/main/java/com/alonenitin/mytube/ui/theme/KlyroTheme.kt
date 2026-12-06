package com.alonenitin.mytube.ui.theme

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val KlyroColors = darkColorScheme(
    primary = Color(0xFF8B7CFF),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF48D7C4),
    onSecondary = Color(0xFF071B18),
    background = Color(0xFF0B0B10),
    onBackground = Color(0xFFF5F4FA),
    surface = Color(0xFF15151E),
    onSurface = Color(0xFFF5F4FA),
    surfaceVariant = Color(0xFF22222E),
    onSurfaceVariant = Color(0xFFB9B7C8),
    error = Color(0xFFFF6B78)
)

/**
 * Shared visual foundation for new native Klyro screens.
 * Existing WebView screens remain untouched until each native replacement is verified.
 */
@Composable
fun KlyroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KlyroColors,
        typography = Typography(),
        content = content
    )
}

@Composable
fun KlyroScreenSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp), content = content)
    }
}

@Composable
fun KlyroSectionTitle(title: String, supportingText: String? = null) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun KlyroPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        Text(text = text, fontWeight = FontWeight.SemiBold)
    }
}
