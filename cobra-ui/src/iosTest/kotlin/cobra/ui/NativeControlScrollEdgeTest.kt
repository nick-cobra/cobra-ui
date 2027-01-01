package cobra.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.cValue
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.QuartzCore.CALayer
import platform.UIKit.UIColor
import platform.UIKit.UIControl
import platform.UIKit.UIView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val WIDTH = 402
private const val HEIGHT = 500

/** The scroll area lies between these, in points from the top. */
private const val AREA_TOP = 100
private const val AREA_BOTTOM = 300
private val AREA = AREA_TOP..<AREA_BOTTOM

/** The top of the control when the page has not scrolled. */
private const val START = 400

/** How far the mark on a control reaches past its frame, like the glow of glass. */
private const val GLOW = 6.0

/**
 * A Compose scroll area cuts the native controls off where it ends. The page is drawn from its UIKit layers. Those do not
 * draw glass, so each control has a mark in place of it.
 */
@OptIn(ExperimentalForeignApi::class)
class NativeControlScrollEdgeTest {
    private val controls: Map<String, @Composable () -> Unit> = mapOf(
        "button" to { NativeButton("Continue", {}) },
        "icon button" to { NativeIconButton(NativeIcon("plus", ImageVector.Builder("plus", 24.dp, 24.dp, 24f, 24f).build()), "Add", {}) },
        "segmented control" to {
            NativeSegmentedControl(listOf(NativeSegment("a", "Week"), NativeSegment("b", "Month")), "a", {})
        },
        "switch" to { NativeSwitch(true, {}, contentDescription = "Wi-Fi") },
        "display-only switch" to { NativeSwitch(true, null) },
        // Higher than the area, so both ends can be cut.
        "tall button" to { NativeButton("Continue", {}, Modifier.height(300.dp)) },
        // Cut at one end, it can end a point before the other end of the area, and its mark goes past that.
        "button as tall as the area" to { NativeButton("Continue", {}, Modifier.height(205.dp)) },
    )

    @Test
    fun aControlIsDrawnOnlyInsideItsScrollArea() = onEachControl { name, scrollTo ->
        // From below the area to above it, and back.
        val almostWhole = if (control.heightInPoints > 200) listOf(101, 94) else emptyList()
        for (top in listOf(400, 290, 200) + almostWhole + listOf(90, 40, -210, 40, 90, 200, 290, 400)) {
            scrollTo(top)
            val drawn = drawnPoints()
            assertEquals(emptyList(), drawn.filter { it.y !in AREA }.take(3), "$name at $top")
            assertEquals(isVisible(top), drawn.isNotEmpty(), "$name at $top")
        }
    }

    /** VoiceOver passes over a control that a view cuts to no size, also when it then scrolls into view. */
    @Test
    fun aControlOutsideItsScrollAreaIsNotCutToNoSize() = onEachControl { name, scrollTo ->
        for (top in listOf(400, 200, -210, 400)) {
            scrollTo(top)
            val cutting = generateSequence(control.superview) { it.superview }.takeWhile { it != root }
                .filter { it.clipsToBounds || it.layer.mask != null }
            for (clip in cutting) {
                assertTrue(clip.bounds.useContents { size.width > 0 && size.height > 0 }, "$name at $top is cut to no size")
            }
        }
    }

    /** Glass, shadows and the sides of a switch reach past the frame. Only the end of the scroll area may cut them. */
    @Test
    fun theVisiblePartIsDrawnAsWithoutCutting() = theVisiblePartIsWhole(Alignment.CenterHorizontally)

    @Test
    fun theVisiblePartIsDrawnAsWithoutCuttingAtTheSidesOfThePage() {
        theVisiblePartIsWhole(Alignment.Start)
        theVisiblePartIsWhole(Alignment.End)
    }

    private fun theVisiblePartIsWhole(side: Alignment.Horizontal) = onEachControl(side) { name, scrollTo ->
        // A switch is a little lower than its place, in the middle of it. The others are not.
        var offset: Double? = null
        for (top in listOf(200, 290, 90, 40, 200).filter { isVisible(it) }) {
            scrollTo(top)
            val controlTop = control.convertPoint(control.bounds.useContents { cValue<CGPoint> { x = origin.x; y = origin.y } }, toView = root)
            val below = controlTop.useContents { y } - top
            assertEquals(offset ?: below.coerceIn(0.0, 10.0), below, 0.5, "$name is out of place at $top")
            offset = offset ?: below
            val drawn = drawnPoints()
            val clips = generateSequence(control.superview) { it.superview }.takeWhile { it != root }.filter { it.clipsToBounds }.toList()
            clips.forEach { it.clipsToBounds = false }
            val whole = drawnPoints()
            clips.forEach { it.clipsToBounds = true }
            // If a long part is visible, what the control draws past its other end is cut too. A bar can be right there.
            val visible = maxOf(AREA_TOP, top)..<minOf(AREA_BOTTOM, top + control.heightInPoints.toInt())
            val expected = whole.filter { it.y in if (visible.count() > 100) visible else AREA }.toSet()
            assertEquals(emptyList(), ((expected - drawn) + (drawn - expected)).take(3), "$name at $top")
        }
    }

    private fun onEachControl(side: Alignment.Horizontal = Alignment.CenterHorizontally, check: ButtonWindow.(name: String, scrollTo: (Int) -> Unit) -> Unit) {
        for ((name, content) in controls) {
            val scroll = ScrollState(0)
            buttonWindow({ Page(scroll, side, content) }, height = HEIGHT.toDouble()) {
                val mark = CALayer()
                mark.backgroundColor = UIColor.redColor.CGColor
                control.bounds.useContents {
                    mark.frame = CGRectMake(-GLOW, -GLOW, size.width + 2 * GLOW, size.height + 2 * GLOW)
                }
                control.layer.addSublayer(mark)
                check(name) { top ->
                    scroll.dispatchRawDelta(((START - top) * window.screen.scale - scroll.value).toFloat())
                    // A few frames. Nothing moves after them.
                    repeat(4) { NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.03)) }
                    assertEquals(START - top, (scroll.value / window.screen.scale).toInt(), "the page did not scroll")
                }
            }
        }
    }

    @Composable
    private fun Page(scroll: ScrollState, side: Alignment.Horizontal, control: @Composable () -> Unit) {
        Column(
            modifier = Modifier.padding(top = AREA_TOP.dp).height((AREA_BOTTOM - AREA_TOP).dp).fillMaxWidth().verticalScroll(scroll),
            horizontalAlignment = side,
        ) {
            Spacer(Modifier.height((START - AREA_TOP).dp))
            control()
            Spacer(Modifier.height(HEIGHT.dp))
        }
    }

    private val ButtonWindow.control: UIControl get() = root.withDescendants().first { it is UIControl } as UIControl

    private fun ButtonWindow.isVisible(top: Int): Boolean = top < AREA_BOTTOM && top + control.heightInPoints > AREA_TOP

    private data class Point(val x: Int, val y: Int)

    /** The points where the page differs from the same page with its control hidden. */
    private fun ButtonWindow.drawnPoints(): Set<Point> {
        val shown = root.draw()
        control.hidden = true
        val empty = root.draw()
        control.hidden = false
        return shown.indices.filter { shown[it] != empty[it] }.mapTo(mutableSetOf()) { Point(it % WIDTH, it / WIDTH) }
    }

    /** The view and everything in it, from the top left. */
    private fun UIView.draw(): UIntArray {
        val pixels = UIntArray(WIDTH * HEIGHT)
        pixels.usePinned { bytes ->
            val space = CGColorSpaceCreateDeviceRGB()
            val context = CGBitmapContextCreate(
                bytes.addressOf(0), WIDTH.toULong(), HEIGHT.toULong(), 8u, (WIDTH * 4).toULong(),
                space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
            )
            CGContextTranslateCTM(context, 0.0, HEIGHT.toDouble())
            CGContextScaleCTM(context, 1.0, -1.0)
            layer.renderInContext(context)
            CGContextRelease(context)
            CGColorSpaceRelease(space)
        }
        return pixels
    }
}
