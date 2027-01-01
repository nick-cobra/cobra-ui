package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIAction
import platform.UIKit.UIActivityIndicatorView
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfigurationCornerStyleCapsule
import platform.UIKit.UIImage
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UIMenuElementAttributesDestructive
import platform.UIKit.UIMenuElementAttributesDisabled
import platform.UIKit.accessibilityLabel
import platform.UIKit.isAccessibilityElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val AndroidImage = ImageVector.Builder("unused on iOS", 24.dp, 24.dp, 24f, 24f).build()
private val Share = NativeIcon("square.and.arrow.up", AndroidImage)
private val Trash = NativeIcon("trash", AndroidImage)
private val Unknown = NativeIcon("cobra.no.such.symbol", AndroidImage)

@OptIn(ExperimentalForeignApi::class)
class NativeIconIosTest {
    private val ranges = if (isIos26OrLater()) listOf(false, true) else listOf(false)

    /** UIKit gives each image the traits of its place, so equal symbols can be unequal images. */
    private val UIImage.symbolName: String get() = assertNotNull(Regex("symbol\\(system: ([^)]+)\\)").find(description!!)).groupValues[1]

    @Test
    fun aButtonShowsItsIconBesideItsLabelAndAnIconButtonOnlyItsIcon() = buttonWindow({
        Column {
            NativeButton("Send", {}, icon = Share)
            NativeIconButton(Share, "Share", {})
        }
    }) {
        val (text, icon) = buttons
        assertEquals("Send", text.configuration?.title)
        assertEquals(Share.symbol, text.configuration?.image?.symbolName)
        assertTrue(text.imageView!!.frame.useContents { origin.x } < text.titleLabel!!.frame.useContents { origin.x })
        assertNull(icon.configuration?.title)
        assertEquals(Share.symbol, icon.configuration?.image?.symbolName)
        assertEquals(icon.widthInPoints, icon.heightInPoints)
        assertTrue(icon.widthInPoints >= 44)
        assertEquals(UIButtonConfigurationCornerStyleCapsule, icon.configuration?.cornerStyle)
    }

    @Test
    fun anIconHasTheColourOfItsLabelInEveryStyleRoleAndState() {
        for (glass in ranges) for (style in NativeButtonStyle.entries) for (role in NativeButtonRole.entries) for (enabled in listOf(true, false)) {
            buttonWindow({
                Column {
                    IosNativeButton("Send", {}, style = style, role = role, enabled = enabled, glass = glass, icon = Share)
                    IosNativeButton("Share", {}, style = style, role = role, enabled = enabled, glass = glass, icon = Share, iconOnly = true)
                    if (glass == isIos26OrLater()) {
                        NativeButton("Send", {}, style = style, role = role, enabled = enabled, icon = Share)
                        NativeIconButton(Share, "Share", {}, style = style, role = role, enabled = enabled)
                    }
                }
            }) {
                val case = "glass=$glass $style $role enabled=$enabled"
                val text = buttons.first()
                val expected = text.titleLabel!!.textColor.toComposeColor(text.traitCollection)
                for (button in buttons) {
                    assertTrue(button.configuration!!.image!!.isSymbolImage(), case)
                    assertNull(button.configuration!!.imageColorTransformer, case)
                    assertEquals(text.configuration!!.baseForegroundColor, button.configuration!!.baseForegroundColor, case)
                    assertEquals(expected, button.imageView!!.tintColor.toComposeColor(button.traitCollection), case)
                    // Glass ignores that tint, so there an image needs its own colour. PackagingIconTests looks at the pixels.
                    val coloured = glass && enabled && style != NativeButtonStyle.Plain &&
                        (style == NativeButtonStyle.Prominent || role == NativeButtonRole.Destructive)
                    val mode = button.configuration!!.image!!.renderingMode
                    assertEquals(coloured, mode == UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal, case)
                }
            }
        }
    }

    @Test
    fun anIconGrowsWithTheTextSize() {
        buttonWindow({
            Column {
                NativeButton("Send", {}, icon = Share)
                NativeIconButton(Share, "Share", {})
            }
        }) {
            fun heights() = buttons.map { it.imageView!!.heightInPoints }
            val before = heights()
            setTextSize(TestTextSize.Largest)
            val after = heights()
            for (i in before.indices) assertTrue(after[i] > before[i] * 1.5, "${before[i]} became ${after[i]}")
            assertEquals(buttons[1].widthInPoints, buttons[1].heightInPoints)
        }
    }

    @Test
    fun whileBusyTheSpinnerReplacesTheIconAndTheSizeStays() {
        for (style in NativeButtonStyle.entries) {
            var busy by mutableStateOf(false)
            buttonWindow({
                Column {
                    NativeButton("Send", {}, style = style, busy = busy, icon = Share)
                    NativeIconButton(Share, "Share", {}, style = style, busy = busy)
                }
            }) {
                fun sizes() = buttons.map { it.widthInPoints to it.heightInPoints }
                fun spinners() = buttons.map { button -> button.subviews.count { it is UIActivityIndicatorView } }
                fun visible() = buttons.map { it.imageView!!.tintColor.toComposeColor(it.traitCollection).alpha > 0f }
                val before = sizes()
                assertEquals(listOf(true, true), visible())
                busy = true
                settle()
                assertEquals(before, sizes(), "$style")
                assertEquals(listOf(1, 1), spinners())
                assertEquals(listOf(false, false), visible(), "$style: the icon is still drawn")
                busy = false
                settle()
                assertEquals(before, sizes(), "$style")
                assertEquals(listOf(0, 0), spinners())
                assertEquals(listOf(true, true), visible())
            }
        }
    }

    @Test
    fun voiceOverGetsOneLabelledButtonAndNoIcon() = buttonWindow({
        Column {
            NativeButton("Send", {}, icon = Share)
            NativeIconButton(Share, "Share", {})
        }
    }) {
        assertEquals(listOf<String?>("Send", "Share"), buttons.map { it.accessibilityLabel })
        // VoiceOver does not look inside an element.
        assertTrue(buttons.all { it.isAccessibilityElement })
    }

    @Test
    fun anUnknownSymbolLeavesTheText() {
        buttonWindow({
            Column {
                NativeButton("Send", {}, icon = Unknown)
                NativeButton("Send", {})
                NativeIconButton(Unknown, "Share", {})
                NativeButton("Share", {})
            }
        }) {
            assertTrue(buttons.all { it.configuration?.image == null })
            assertEquals(listOf<String?>("Send", "Send", "Share", "Share"), buttons.map { it.configuration?.title })
            val sizes = buttons.map { it.widthInPoints to it.heightInPoints }
            assertEquals(sizes[1], sizes[0], "as a button without an icon")
            assertEquals(sizes[3], sizes[2], "as a button without an icon")
        }
    }

    @Test
    fun anIconButtonCanChangeItsIconAndStretch() {
        var icon by mutableStateOf(Unknown)
        var calls = 0
        buttonWindow({ NativeIconButton(icon, "Share", { calls++ }, Modifier.fillMaxWidth()) }) {
            val button = buttons.single()
            icon = Trash
            settle()
            assertEquals(Trash.symbol, button.configuration?.image?.symbolName)
            assertNull(button.configuration?.title)
            assertEquals(402.0, button.widthInPoints)
            button.performPrimaryAction()
            assertEquals(1, calls)
        }
    }

    private val UIButton.menuActions: List<UIAction> get() = menu!!.children.map { it as UIAction }

    @Test
    fun aMenuGivesUIKitTheIconOfEachItemAndItsRole() = buttonWindow({
        NativeOverflowMenu(
            icon = { Text("More") },
            contentDescription = "Actions",
            items = listOf(
                NativeMenuItem("Share", {}, icon = Share),
                NativeMenuItem("Print", {}),
                NativeMenuItem("Delete", {}, destructive = true, icon = Trash),
                NativeMenuItem("Remove", {}, enabled = false, icon = Trash),
                NativeMenuItem("Odd", {}, icon = Unknown),
            ),
            selectedIndicator = {},
        )
    }) {
        val actions = buttons.single().menuActions
        assertEquals(listOf(Share.symbol, null, Trash.symbol, Trash.symbol, null), actions.map { it.image?.symbolName })
        assertEquals(listOf("Share", "Print", "Delete", "Remove", "Odd"), actions.map { it.title })
        // UIKit draws a symbol in the colour of its title.
        assertEquals(listOf(0uL, 0uL, UIMenuElementAttributesDestructive, UIMenuElementAttributesDisabled, 0uL), actions.map { it.attributes })
        assertTrue(actions.mapNotNull { it.image }.all { it.isSymbolImage() })
    }

    @Test
    fun anIconThatChangesWhileTheMenuIsOpenIsThereTheNextTime() {
        var icon by mutableStateOf(Share)
        val events = mutableListOf<Boolean>()
        buttonWindow({
            NativeOverflowMenu({ Text("More") }, "Actions", listOf(NativeMenuItem("Item", {}, icon = icon)), {}, onExpandedChange = { events += it })
        }) {
            val button = buttons.single()
            button.sendActionsForControlEvents(platform.UIKit.UIControlEventTouchDown)
            assertEquals(listOf(true), events)
            icon = Trash
            settle()
            assertEquals(listOf(true, false), events, "the open menu closes")
            assertEquals(Trash.symbol, button.menuActions.single().image?.symbolName)
        }
    }
}
