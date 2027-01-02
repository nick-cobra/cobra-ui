package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Native resting height on iOS; whether Android offers a partially expanded anchor. */
public enum class NativeSheetDetent { Medium, Large }

/**
 * The sheet is as high as its content, up to the height of a large sheet. It follows when the content changes.
 *
 * [showsGrabber] counts on iOS and can change while the sheet is open. The space above the content stays the same.
 * Android keeps Material's handle.
 */
@Immutable
public class NativeSheetContentHeight(public val showsGrabber: Boolean = true) {
    override fun equals(other: Any?): Boolean = other is NativeSheetContentHeight && other.showsGrabber == showsGrabber

    override fun hashCode(): Int = showsGrabber.hashCode()
}

/**
 * Surface backing for native sheets.
 *
 * [Opaque] keeps the caller's Material container colour (the default).
 * [SystemMaterial] clears the Compose and controller backing on iOS so the platform's native sheet
 * material (Liquid Glass on iOS 26+; system material blur on iOS 16–25) shows through. Android
 * retains its standard Material 3 bottom-sheet container.
 */
public enum class NativeSheetBackground { Opaque, SystemMaterial }

/** True inside a sheet whose platform controller supplies its dismissal button. */
public val LocalNativeSheetDismissButton = staticCompositionLocalOf { false }

/** The [NativeSheetBackground] mode applied to the enclosing sheet presentation. */
public val LocalNativeSheetBackground: ProvidableCompositionLocal<NativeSheetBackground> =
    staticCompositionLocalOf { NativeSheetBackground.Opaque }

/**
 * Present shared content for as long as this call remains composed.
 * [dismissGuarded] vetoes user dismissal on the open sheet. The caller owns visibility and writes.
 * [environment] supplies the live theme and feature owners without copying host input/window locals. By default these are
 * the ones around this call.
 * [modifier] applies to the Android surface; iOS presents a separate native controller.
 * [dismissButtonTitle] opts into iOS's standard Close item; Android content keeps its own control. Its text can change
 * while the sheet is open. A change to or from null presents a new sheet on iOS.
 * Each tap on that item is a request: if the caller keeps the sheet, the item works again. A caller that needs time
 * before it closes the sheet sets [dismissGuarded] meanwhile.
 * [LocalNativeSheetDismissButton] tells the presented content when the platform supplies that item.
 * [background] selects opaque container backing or transparent system material on iOS.
 */
@Composable
public expect fun NativeSheet(
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
    detent: NativeSheetDetent = NativeSheetDetent.Large,
    dismissGuarded: Boolean = false,
    modifier: Modifier = Modifier,
    dismissButtonTitle: String? = null,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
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
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
    detent: NativeSheetDetent = NativeSheetDetent.Large,
    dismissGuarded: Boolean = false,
    modifier: Modifier = Modifier,
    dismissButtonTitle: String? = null,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    content: @Composable () -> Unit,
)

/**
 * A sheet that is as high as its content, without an empty area below it.
 *
 * On iOS that is the content, the space for the grabber, the bar with Close and the safe area at the bottom, and never
 * more than a large sheet. Content that needs more scrolls, if you made it scrollable. The sheet keeps the safe area at
 * the bottom free, so the content must not add it again. Content that fills the height it gets, as with
 * `fillMaxSize()`, makes the sheet as high as a large one. On Android the sheet is as high as its content too, and has no
 * partial stop.
 *
 * The sheet has one height, so a drag can only close it, and [holdDetent] refuses that. It still follows its content.
 * The other parameters are those of the functions with a [NativeSheetDetent].
 */
@Composable
public expect fun NativeSheet(
    contentHeight: NativeSheetContentHeight,
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
    holdDetent: Boolean = false,
    dismissGuarded: Boolean = false,
    modifier: Modifier = Modifier,
    dismissButtonTitle: String? = null,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    content: @Composable () -> Unit,
)
