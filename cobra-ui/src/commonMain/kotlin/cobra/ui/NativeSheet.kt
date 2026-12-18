package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Native resting height on iOS; whether Android offers a partially expanded anchor. */
public enum class NativeSheetDetent { Medium, Large }

/** True inside a sheet whose platform controller supplies its dismissal button. */
public val LocalNativeSheetDismissButton = staticCompositionLocalOf { false }

/**
 * Present shared content for as long as this call remains composed.
 * [dismissGuarded] vetoes user dismissal on the open sheet. The caller owns visibility and writes.
 * [environment] supplies the live theme and feature owners without copying host input/window locals.
 * [modifier] applies to the Android surface; iOS presents a separate native controller.
 * [dismissButtonTitle] opts into iOS's standard Close item; Android content keeps its own control.
 * [LocalNativeSheetDismissButton] tells the presented content when the platform supplies that item.
 */
@Composable
public expect fun NativeSheet(
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent = NativeSheetDetent.Large,
    dismissGuarded: Boolean = false,
    modifier: Modifier = Modifier,
    dismissButtonTitle: String? = null,
    content: @Composable () -> Unit,
)

/**
 * While [holdDetent] is true, allow initial presentation but refuse user changes of
 * resting height and dismissal. On iOS the single detent only needs a dismissal guard.
 * Releasing the hold leaves [dismissGuarded] in effect independently.
 */
@Composable
public expect fun NativeSheet(
    holdDetent: Boolean,
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent = NativeSheetDetent.Large,
    dismissGuarded: Boolean = false,
    modifier: Modifier = Modifier,
    dismissButtonTitle: String? = null,
    content: @Composable () -> Unit,
)
