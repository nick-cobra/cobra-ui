package cobra.sample

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.CobraThemeFromMaterial
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeButton
import cobra.ui.NativeButtonRole
import cobra.ui.NativeButtonStyle
import cobra.ui.NativeDatePickerSheet
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativeMenuAnchor
import cobra.ui.NativeMenuItem
import cobra.ui.NativePickerLabels
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetDetent
import cobra.ui.createCobraUIContentView
import kotlinx.datetime.LocalDate

private val BrandLightScheme = lightColorScheme(
    primary = Color(0xFF9A3F12),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBCC),
    onPrimaryContainer = Color(0xFF360F00),
    secondary = Color(0xFF1B6B5B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFA8F2DF),
    onSecondaryContainer = Color(0xFF00201A),
    background = Color(0xFFFFF8F3),
    onBackground = Color(0xFF241914),
    surface = Color(0xFFFFF8F3),
    onSurface = Color(0xFF241914),
    surfaceVariant = Color(0xFFF4DED3),
    onSurfaceVariant = Color(0xFF53433B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF1E8),
    surfaceContainer = Color(0xFFFCEADF),
    surfaceContainerHigh = Color(0xFFF6E4D9),
    surfaceContainerHighest = Color(0xFFF0DED3),
    outline = Color(0xFF85736A),
    outlineVariant = Color(0xFFD8C2B7),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val BrandDarkScheme = darkColorScheme(
    primary = Color(0xFFFFB68F),
    onPrimary = Color(0xFF561F00),
    primaryContainer = Color(0xFF792F06),
    onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFF8CD5C3),
    onSecondary = Color(0xFF00382E),
    secondaryContainer = Color(0xFF005144),
    onSecondaryContainer = Color(0xFFA8F2DF),
    background = Color(0xFF1B120D),
    onBackground = Color(0xFFF0DFD6),
    surface = Color(0xFF1B120D),
    onSurface = Color(0xFFF0DFD6),
    surfaceVariant = Color(0xFF53433B),
    onSurfaceVariant = Color(0xFFD8C2B7),
    surfaceContainerLowest = Color(0xFF150D08),
    surfaceContainerLow = Color(0xFF231914),
    surfaceContainer = Color(0xFF281D18),
    surfaceContainerHigh = Color(0xFF332822),
    surfaceContainerHighest = Color(0xFF3E322C),
    outline = Color(0xFFA08D83),
    outlineVariant = Color(0xFF53433B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val BrandShapes = Shapes(medium = RoundedCornerShape(10.dp))
private val BrandTypography = Typography()
private val BrandPickerLabels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

/** Android brand-theme sample page exercising CobraThemeFromMaterial across controls and overlays. */
fun createBrandThemeView(
    context: Context,
    initialOverlay: String? = null,
) = createCobraUIContentView(context) {
    val scheme = if (isSystemInDarkTheme()) BrandDarkScheme else BrandLightScheme
    MaterialTheme(colorScheme = scheme, typography = BrandTypography, shapes = BrandShapes) {
        CobraThemeFromMaterial {
            var menuExpanded by remember { mutableStateOf(initialOverlay == "menu") }
            var alertOpen by remember { mutableStateOf(initialOverlay == "alert") }
            var sheetOpen by remember { mutableStateOf(initialOverlay == "sheet") }
            var datePickerOpen by remember { mutableStateOf(initialOverlay == "date") }
            var pickedDate by remember { mutableStateOf(LocalDate(2026, 8, 14)) }
            val colors = CobraTheme.colors
            val spacing = CobraTheme.spacing

            Surface(Modifier.fillMaxSize(), color = colors.background) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.screenHorizontal, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Brand theme", style = CobraTheme.typography.largeTitle, color = colors.label)
                    Text(
                        "CobraThemeFromMaterial • isDark=${CobraTheme.appearance.isDark} • Date: $pickedDate",
                        style = CobraTheme.typography.secondary,
                        color = colors.secondaryLabel,
                    )

                    Text("Buttons", style = CobraTheme.typography.headline, color = colors.label)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeButton(
                            label = "Add session",
                            onClick = {},
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Standard,
                            role = NativeButtonRole.Normal,
                        )
                        NativeButton(
                            label = "Save schedule",
                            onClick = {},
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Prominent,
                            role = NativeButtonRole.Normal,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeButton(
                            label = "Clear draft",
                            onClick = {},
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Standard,
                            role = NativeButtonRole.Destructive,
                        )
                        NativeButton(
                            label = "Delete session",
                            onClick = {},
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Prominent,
                            role = NativeButtonRole.Destructive,
                        )
                    }

                    Text("Overlays", style = CobraTheme.typography.headline, color = colors.label)
                    NativeMenuAnchor(
                        contentDescription = "Brand menu",
                        items = listOf(
                            NativeMenuItem("Upcoming sessions", { menuExpanded = false }, id = "upcoming", selected = true, icon = SampleIcons.List),
                            NativeMenuItem("Edit squad", { menuExpanded = false }, id = "edit", icon = SampleIcons.Edit),
                            NativeMenuItem("Delete season", { menuExpanded = false }, id = "delete", dividerBefore = true, destructive = true, icon = SampleIcons.Delete),
                        ),
                        selectedIndicator = { Text("✓", color = MaterialTheme.colorScheme.primary) },
                        expanded = menuExpanded,
                        onExpandedChange = { menuExpanded = it },
                    ) {
                        NativeButton(
                            label = "Open menu",
                            onClick = { menuExpanded = true },
                            style = NativeButtonStyle.Standard,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeButton(
                            label = "Open alert",
                            onClick = { alertOpen = true },
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Standard,
                        )
                        NativeButton(
                            label = "Open sheet",
                            onClick = { sheetOpen = true },
                            modifier = Modifier.weight(1f),
                            style = NativeButtonStyle.Standard,
                        )
                    }
                    NativeButton(
                        label = "Open date picker",
                        onClick = { datePickerOpen = true },
                        style = NativeButtonStyle.Prominent,
                    )
                }
            }

            if (alertOpen) {
                NativeAlertDialog(
                    title = "Publish schedule?",
                    text = "Coaches and players will see the updated training times.",
                    confirm = NativeDialogAction(
                        label = "Publish",
                        style = NativeDialogActionStyle.Default,
                        onClick = { alertOpen = false },
                    ),
                    dismiss = NativeDialogAction(
                        label = "Cancel",
                        style = NativeDialogActionStyle.Cancel,
                        onClick = { alertOpen = false },
                    ),
                    onDismissRequest = { alertOpen = false },
                )
            }

            if (sheetOpen) {
                NativeSheet(
                    onDismissRequest = { sheetOpen = false },
                    detent = NativeSheetDetent.Medium,
                    dismissButtonTitle = "Close",
                ) {
                    val sheetColors = CobraTheme.colors
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CobraTheme.spacing.screenHorizontal, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Session filters", style = CobraTheme.typography.title, color = sheetColors.label)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(14.dp),
                        ) {
                            Text(
                                "Material secondaryContainer and CobraTheme.colors both reach the sheet.",
                                style = CobraTheme.typography.body,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        NativeButton(
                            label = "Apply filters",
                            onClick = { sheetOpen = false },
                            style = NativeButtonStyle.Prominent,
                        )
                    }
                }
            }

            if (datePickerOpen) {
                NativeDatePickerSheet(
                    title = "Session date",
                    initial = pickedDate,
                    labels = BrandPickerLabels,
                    onPicked = { pickedDate = it; datePickerOpen = false },
                    onDismissRequest = { datePickerOpen = false },
                )
            }
        }
    }
}
