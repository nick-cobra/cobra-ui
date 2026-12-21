package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
    internal val steps = mutableStateListOf("Glass Overview")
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
    CobraTheme(darkTheme = darkOverride) {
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
            HorizontalDivider(color = colors.separator)
            ColorSwatchRow("background", colors.background, colors.label, colors.separator)
            ColorSwatchRow("groupedBackground", colors.groupedBackground, colors.label, colors.separator)
            ColorSwatchRow("secondaryGrouped", colors.secondaryGroupedBackground, colors.label, colors.separator)
            ColorSwatchRow("label / secondary", colors.label, colors.secondaryLabel, colors.separator)
            ColorSwatchRow("fill", colors.fill, colors.label, colors.separator)
            ColorSwatchRow("accent", colors.accent, colors.onAccent, colors.separator)
            ColorSwatchRow("destructive", colors.destructive, colors.onDestructive, colors.separator)
            Button(
                onClick = {
                    state.steps.clear()
                    state.steps.add("Glass Overview")
                    state.glassSheetOpen = true
                },
            ) {
                Text("Open glass step sheet")
            }
        }

        if (state.glassSheetOpen) {
            val env = rememberNativePresentationEnvironment { body ->
                CobraTheme(darkTheme = darkOverride) { body() }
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
private fun ColorSwatchRow(name: String, swatch: Color, textColor: Color, borderColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = CobraTheme.colors.secondaryLabel)
        Box(
            modifier = Modifier
                .size(width = 72.dp, height = 22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(swatch)
                .border(0.5.dp, borderColor, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("Aa", style = MaterialTheme.typography.labelSmall, color = textColor)
        }
    }
}
