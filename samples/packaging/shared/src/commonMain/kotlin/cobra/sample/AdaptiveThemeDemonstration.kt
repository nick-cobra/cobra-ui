package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.LocalNativeSheetBackground
import cobra.ui.LocalNativeStepSheetChrome
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeSheetDetent
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.rememberNativePresentationEnvironment

public class AdaptiveThemeDemoState {
    internal var glassSheetOpen by mutableStateOf(false)
    internal var customScheme by mutableStateOf(false)
    internal val steps = mutableStateListOf("Glass Overview")
}

/** iOS keeps its UIKit colours whatever scheme an app supplies, so it offers no choice of scheme. */
internal expect val offersCustomMaterialScheme: Boolean

private val CustomLightScheme = lightColorScheme(
    primary = Color(0xFF9A3F12),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFFFF8F0),
    onBackground = Color(0xFF2B1A10),
    surface = Color(0xFFFFF1E2),
    onSurface = Color(0xFF2B1A10),
    surfaceVariant = Color(0xFFF6DEC8),
    onSurfaceVariant = Color(0xFF5F4535),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFEAD5),
    surfaceContainer = Color(0xFFFDE2C8),
    surfaceContainerHigh = Color(0xFFF8D9BB),
    surfaceContainerHighest = Color(0xFFF2CFAD),
    outline = Color(0xFF8F6D57),
    outlineVariant = Color(0xFFDDBDA5),
)

private val CustomDarkScheme = darkColorScheme(
    primary = Color(0xFFFFB68F),
    onPrimary = Color(0xFF552000),
    background = Color(0xFF1C110A),
    onBackground = Color(0xFFF6DED1),
    surface = Color(0xFF24170F),
    onSurface = Color(0xFFF6DED1),
    surfaceVariant = Color(0xFF52382A),
    onSurfaceVariant = Color(0xFFDDBDA9),
    surfaceContainerLowest = Color(0xFF140B06),
    surfaceContainerLow = Color(0xFF2E1D13),
    surfaceContainer = Color(0xFF3A2619),
    surfaceContainerHigh = Color(0xFF472F20),
    surfaceContainerHighest = Color(0xFF543928),
    outline = Color(0xFFA68875),
    outlineVariant = Color(0xFF674A3A),
)

/** The section and its sheet share this root. The custom scheme shows an app that has its own Material theme. */
@Composable
private fun AdaptiveThemeRoot(customScheme: Boolean, darkTheme: Boolean?, content: @Composable () -> Unit) {
    val currentContent by rememberUpdatedState(content)
    // The two branches would otherwise rebuild the content, and a screen reader would lose the control just pressed.
    val keptContent = remember { movableContentOf { currentContent() } }
    if (!customScheme) {
        CobraTheme(darkTheme = darkTheme, content = keptContent)
        return
    }
    val dark = darkTheme ?: isSystemInDarkTheme()
    val scheme = if (dark) CustomDarkScheme else CustomLightScheme
    MaterialTheme(colorScheme = scheme) {
        CobraTheme(
            androidColorScheme = scheme,
            darkTheme = dark,
            applyMaterialTheme = false,
            content = keptContent,
        )
    }
}

@Composable
internal fun AdaptiveThemeDemonstration(
    appearanceMode: String,
    state: AdaptiveThemeDemoState,
) {
    val darkOverride = when (appearanceMode) {
        "Light" -> false
        "Dark" -> true
        else -> null
    }
    AdaptiveThemeRoot(state.customScheme, darkOverride) {
        val colors = CobraTheme.colors
        val appearance = CobraTheme.appearance
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.groupedBackground)
                .border(1.dp, colors.separator, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Adaptive theme",
                style = MaterialTheme.typography.titleMedium,
                color = colors.label,
            )
            Text(
                text = "dark=${appearance.isDark} contrast=${appearance.isHighContrast} " +
                    "reduceTransparency=${appearance.reduceTransparency} elevated=${appearance.isElevated}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryLabel,
            )
            if (offersCustomMaterialScheme) {
                TextButton(onClick = { state.customScheme = !state.customScheme }) {
                    Text(if (state.customScheme) "Material scheme: Custom" else "Material scheme: System")
                }
            }
            HorizontalDivider(color = colors.separator)
            ColorSwatchRow("background", colors.background, colors.label, colors.separator)
            ColorSwatchRow("groupedBackground", colors.groupedBackground, colors.label, colors.separator)
            ColorSwatchRow("secondaryGrouped", colors.secondaryGroupedBackground, colors.label, colors.separator)
            ColorSwatchRow("label / secondary", colors.label, colors.secondaryLabel, colors.separator)
            ColorSwatchRow("fill", colors.fill, colors.label, colors.separator)
            ColorSwatchRow("accent", colors.accent, colors.onAccent, colors.separator, Modifier.testTag("adaptive-accent"))
            ColorSwatchRow("destructive", colors.destructive, colors.onDestructive, colors.separator)
            Button(
                onClick = {
                    state.steps.clear()
                    state.steps.add("Glass Overview")
                    state.glassSheetOpen = true
                },
                // Half the height of a button with one line. More lines would reach into rounder corners.
                shape = RoundedCornerShape(20.dp),
            ) {
                Text("Open glass step sheet")
            }
        }

        if (state.glassSheetOpen) {
            val env = rememberNativePresentationEnvironment { body ->
                AdaptiveThemeRoot(state.customScheme, darkOverride, body)
            }
            NativeStepSheet(
                steps = state.steps,
                onBackRequested = {
                    if (state.steps.size > 1) state.steps.removeAt(state.steps.lastIndex)
                },
                stepTitle = { it },
                onDismissRequest = {
                    state.glassSheetOpen = false
                    NativeDismissResult.Accepted
                },
                dismissButtonTitle = "Close",
                environment = env,
                presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Medium),
                background = NativeSheetBackground.SystemMaterial,
                onDismissed = { state.glassSheetOpen = false },
            ) { step ->
                val sheetColors = CobraTheme.colors
                val sheetAppearance = CobraTheme.appearance
                val sheetBg = LocalNativeSheetBackground.current
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!LocalNativeStepSheetChrome.current) {
                        Text(step, style = MaterialTheme.typography.titleLarge, color = sheetColors.label)
                    }
                    Text(
                        text = "Backing: $sheetBg • elevated=${sheetAppearance.isElevated} • dark=${sheetAppearance.isDark}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = sheetColors.secondaryLabel,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(sheetColors.fill)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Step: $step", color = sheetColors.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Native sheet material shows through transparent Compose roots while CobraTheme adapts labels and fills.",
                            color = sheetColors.secondaryLabel,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (state.customScheme) {
                        ColorSwatchRow(
                            "accent",
                            sheetColors.accent,
                            sheetColors.onAccent,
                            sheetColors.separator,
                            Modifier.testTag("adaptive-sheet-accent"),
                        )
                    }
                    if (step == "Glass Overview") {
                        Button(onClick = { state.steps.add("Glass Detail") }) {
                            Text("Push detail step")
                        }
                    } else {
                        Button(onClick = { state.glassSheetOpen = false }) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(
    name: String,
    swatch: Color,
    textColor: Color,
    borderColor: Color,
    swatchModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = CobraTheme.colors.secondaryLabel,
        )
        Box(
            modifier = swatchModifier
                .defaultMinSize(minWidth = 72.dp, minHeight = 22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(swatch)
                .border(0.5.dp, borderColor, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", style = MaterialTheme.typography.labelSmall, color = textColor)
        }
    }
}
