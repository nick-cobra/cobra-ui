package cobra.navigation

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1400dp-h900dp-mdpi")
class CobraListDetailHostJourneyTest {
    @get:Rule(order = 0) val fold = WindowLayoutInfoPublisherRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Key(val entry: NavigationEntry) : NavKey

    private val root = NavigationEntry(NavigationEntryId("recipes"), NavigationDestinationKey("recipes"), null)
    private val width = mutableStateOf(1000.dp)
    private val showListDetail = mutableStateOf(true)
    private val layoutSlot = mutableStateOf(0)
    private val showSecondaryNarrowMount = mutableStateOf(false)
    private val secondaryNarrowTick = mutableStateOf(0)
    private val observedBeforeSubcompose = mutableListOf<Boolean>()
    private val outcomes = mutableListOf<NavigationOutcome>()
    private val selections = mutableListOf<String?>()
    private val questions = mutableListOf<Pair<NavigationEntryAddress, (Boolean) -> Unit>>()
    private var asks = false
    private var mount = 0
    private val resolved = IntArray(1)
    private var shownRoot = root
    private var resolveKey: (Key) -> NavigationEntry? = { if (it.entry == root) shownRoot else it.entry }
    private var onSelection: (NavigationEntry?) -> Unit = {}
    private var onOutcome: (NavigationOutcome) -> Unit = {}
    private var ownOwner: LifecycleOwner? = null
    private var ownScope: CoroutineScope? = null
    private lateinit var host: CobraListDetailHost<Key>
    private lateinit var stack: NavBackStack<Key>
    private lateinit var list: LazyListState
    private lateinit var steps: LazyListState
    private lateinit var owner: LifecycleOwner
    private lateinit var scope: CoroutineScope

    // As in the guide.
    private val saver = listSaver<NavBackStack<Key>, String>(
        save = { keys -> keys.flatMap { listOf(it.entry.id.value, it.entry.destination.value, it.entry.parentId?.value.orEmpty()) } },
        restore = { saved ->
            NavBackStack(*saved.chunked(3).map { (id, destination, parent) ->
                Key(NavigationEntry(NavigationEntryId(id), NavigationDestinationKey(destination),
                    parent.ifEmpty { null }?.let(::NavigationEntryId)))
            }.toTypedArray())
        },
    )

    private fun makeHost(stack: NavBackStack<Key>, counter: IntArray = resolved) = CobraListDetailHost(
        identity = NavigationHostId(NavigationContextId("recipes"), NavigationMountId("mount-${++mount}")),
        backStack = stack, owner = owner, scope = scope,
        resolve = { counter[0]++; resolveKey(it) },
        key = ::Key,
        mayLeaveDetail = { visible, answer -> if (asks) questions += visible to answer else answer(true) },
        onSelectionChange = { selections += it?.destination?.value; onSelection(it) },
        onOutcome = { outcomes += it; onOutcome(it) },
    )

    @Composable
    private fun Recipes() {
        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(width.value, 800.dp))) {
            stack = rememberSaveable(saver = saver) { NavBackStack(Key(root)) }
            owner = ownOwner ?: LocalLifecycleOwner.current
            scope = ownScope ?: rememberCoroutineScope()
            val mounted = remember { makeHost(stack) }
            host = mounted
            DisposableEffect(mounted) { onDispose { mounted.retire() } }
            if (showSecondaryNarrowMount.value) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(500.dp, 800.dp))) {
                    secondaryNarrowTick.value
                    DrawListDetail(mounted)
                }
            }
            if (showListDetail.value) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(width.value, 800.dp))) {
                    when (layoutSlot.value) {
                        0 -> Box { DrawListDetail(mounted) }
                        1 -> Column { DrawListDetail(mounted) }
                        else -> BoxWithConstraints {
                            observedBeforeSubcompose += mounted.showsListAndDetail
                            DrawListDetail(mounted)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DrawListDetail(mounted: CobraListDetailHost<Key>) {
        CobraListDetail(mounted, emptyDetail = { Text("Choose a recipe", Modifier.fillMaxSize()) }) { key ->
            when {
                key.entry == root -> {
                    list = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxSize().testTag("list"), list) {
                        items(60) { Text("Recipe $it", Modifier.fillMaxWidth().clickable { host.select(recipe(it)) }) }
                    }
                }
                key.entry.parentId == root.id -> Column(Modifier.fillMaxSize().testTag("detail")) {
                    var comment by rememberSaveable { mutableStateOf("") }
                    steps = rememberLazyListState()
                    Text("Page of ${key.entry.destination.value}, beside the list: ${host.showsListAndDetail}")
                    OutlinedTextField(comment, { comment = it }, Modifier.testTag("comment"))
                    LazyColumn(state = steps) { items(60) { Text("Step $it", Modifier.fillMaxWidth()) } }
                }
                else -> Text("Above: ${key.entry.destination.value}", Modifier.fillMaxSize())
            }
        }
    }

    private fun recipe(number: Int) = NavigationDestinationKey("Recipe $number")
    private fun mountAt(dp: Int) { width.value = dp.dp; draw() }
    /** Android finds the saved state again only for content that is set in the same way. */
    private fun draw() { compose.runOnUiThread { compose.activity.setContent { Recipes() } }; compose.waitForIdle() }
    private fun resize(dp: Int) { compose.runOnIdle { width.value = dp.dp }; compose.waitForIdle() }
    private fun select(number: Int) { compose.runOnIdle { host.select(recipe(number)) }; compose.waitForIdle() }
    private fun answer(allowed: Boolean, question: Int = questions.lastIndex) {
        compose.runOnIdle { questions[question].second(allowed) }; compose.waitForIdle()
    }
    private fun systemBack() { compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }
    private fun shows(text: String) = compose.onNodeWithText(text).assertIsDisplayed()
    private fun isGone(text: String) = compose.onNodeWithText(text).assertDoesNotExist()
    private fun open() = compose.runOnIdle { stack.map { it.entry.destination.value } }
    private fun request(operation: NavigationOperation) = NavigationRequest(
        NavigationRequestIdentity(assertNotNull(host.navigation.visibleEntry), NavigationOperationId("operation-${outcomes.size}")), operation,
    )
    private fun push(name: String) {
        compose.runOnIdle {
            host.navigation.execute(request(NavigationOperation.Push(
                NavigationEntry(NavigationEntryId(name), NavigationDestinationKey(name), stack.last().entry.id))))
        }
        compose.waitForIdle()
        shows("Above: $name")
    }

    @Test fun aWideWindowShowsBothPartsAndANarrowOneShowsOne() {
        mountAt(840)
        shows("Recipe 0"); shows("Choose a recipe")
        assertNull(compose.runOnIdle { host.selection })
        select(3)
        shows("Recipe 0"); shows("Page of Recipe 3, beside the list: true"); isGone("Choose a recipe")
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        resize(839)
        isGone("Recipe 0"); shows("Page of Recipe 3, beside the list: false")
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        systemBack()
        shows("Recipe 0"); isGone("Choose a recipe")
        assertNull(compose.runOnIdle { host.selection })
        assertEquals(listOf("Recipe 3", null), selections)
    }

    @Test fun aVeryWideWindowHasNoThirdPart() {
        mountAt(1300)
        select(3)
        assertEquals(1300.dp, compose.onNodeWithTag("detail").getUnclippedBoundsInRoot().right)
    }

    @Test fun everythingStaysWhenTheWidthChangesInPlace() {
        mountAt(1000)
        val pages = fillIn()
        for (dp in listOf(500, 1000, 500)) {
            resize(dp)
            shows("Above: Versions")
            assertEquals(pages, compose.runOnIdle { stack.map { it.entry.id } })
            assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        }
        checkOnTheWayBack()
    }

    @Test fun everythingStaysOverANewActivity() {
        mountAt(500)
        val pages = fillIn()
        val before = host
        compose.activityRule.scenario.recreate()
        draw()
        assertTrue(before !== host)
        shows("Above: Versions")
        assertEquals(pages, compose.runOnIdle { stack.map { it.entry.id } })
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        checkOnTheWayBack()
    }

    private fun fillIn(): List<NavigationEntryId> {
        compose.runOnIdle { runBlocking { list.scrollToItem(7, 5) } }
        select(3)
        compose.onNodeWithTag("comment").performTextReplacement("Less sugar")
        compose.runOnIdle { runBlocking { steps.scrollToItem(11, 4) } }
        push("Versions")
        return compose.runOnIdle { stack.map { it.entry.id } }
    }

    /** The window is narrow. */
    private fun checkOnTheWayBack() {
        systemBack()
        shows("Page of Recipe 3, beside the list: false"); shows("Less sugar")
        compose.runOnIdle { assertEquals(11 to 4, steps.firstVisibleItemIndex to steps.firstVisibleItemScrollOffset) }
        systemBack()
        compose.runOnIdle { assertEquals(7 to 5, list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset) }
        assertEquals(listOf("recipes"), open())
    }

    @Test fun backBesideTheListClosesOnlyThePagesAboveTheDetail() {
        mountAt(1000)
        var outside = 0
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.addCallback(owner, object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { outside++ }
            })
        }
        // The host's own handlers must be newer than the one outside, and this also opens the detail in a narrow window.
        resize(500); select(3); resize(1000)
        push("One"); push("Two")
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3", "One"), open())
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals(0, outside)
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals(1, outside)
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        shows("Page of Recipe 3, beside the list: true")
    }

    /** A focused text field would open the keyboard. */
    @Test fun theDetailGetsNoFocusWhenTheListComesBesideIt() {
        mountAt(500)
        select(3)
        resize(1000)
        compose.onNodeWithTag("comment").assertIsDisplayed().assertIsNotFocused()
        select(4)
        compose.onNodeWithTag("comment").assertIsDisplayed().assertIsNotFocused()
    }

    @Test fun aRefusedItemLeavesTheOldOneOpen() {
        asks = true
        mountAt(1000)
        select(3)
        assertEquals(0, questions.size)
        select(3)
        assertEquals(0, questions.size)
        select(4)
        assertEquals(host.navigation.visibleEntry, questions.single().first)
        answer(false)
        answer(true)
        assertEquals(listOf("recipes", "Recipe 3"), open())
        select(5)
        answer(true)
        answer(true)
        assertEquals(listOf("recipes", "Recipe 5"), open())
        assertEquals(listOf<String?>("Recipe 3", "Recipe 5"), selections)
        shows("Page of Recipe 5, beside the list: true")
    }

    @Test fun aQuestionIgnoresOtherItemsAndSurvivesAFoldAndBackAboveTheDetail() {
        asks = true
        mountAt(1000)
        select(3); push("One")
        select(4); select(5)
        assertEquals(1, questions.size)
        resize(500)
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3"), open())
        answer(true)
        assertEquals(listOf("recipes", "Recipe 4"), open())
        shows("Page of Recipe 4, beside the list: false")
    }

    @Test fun aQuestionEndsWhenTheDetailCloses() {
        asks = true
        mountAt(500)
        select(3); select(4)
        systemBack()
        answer(true)
        assertEquals(listOf("recipes"), open())
        select(3)
        answer(true, question = 0)
        assertEquals(listOf("recipes", "Recipe 3"), open())
        select(5)
        // The first answer to this question comes when another detail is open.
        systemBack(); select(6)
        answerReachesNothing()
        assertEquals(listOf("recipes", "Recipe 6"), open())
        select(5)
        answer(true)
        assertEquals(listOf("recipes", "Recipe 5"), open())
    }

    @Test fun aQuestionEndsWithItsHost() {
        asks = true
        mountAt(1000)
        select(3); select(4)
        compose.runOnIdle { host.retire() }
        answer(true)
        select(5)
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals(1, questions.size)
    }

    @Test fun aQuestionEndsWithTheOwnerOfItsHost() {
        val registry = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { registry.lifecycle.currentState = Lifecycle.State.RESUMED }
        ownOwner = registry
        asks = true
        mountAt(1000)
        select(3); select(4)
        compose.runOnIdle { registry.lifecycle.currentState = Lifecycle.State.DESTROYED }
        answerReachesNothing()
        assertEquals(listOf("recipes", "Recipe 3"), open())
    }

    /** The app may have let go of its data already, so the ended host must not ask it anything. */
    private fun answerReachesNothing() = compose.runOnIdle {
        val before = resolved[0]
        questions.last().second(true)
        assertEquals(before, resolved[0])
    }

    @Test fun aQuestionEndsWhenAnotherHostTakesTheStack() {
        asks = true
        mountAt(1000)
        select(3); select(4)
        val successor = compose.runOnIdle { makeHost(stack, IntArray(1)) }
        answerReachesNothing()
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals("Recipe 3", compose.runOnIdle { successor.selection?.destination?.value })
        compose.runOnIdle { successor.retire() }
    }

    @Test fun anAnswerWhileAPageOpensCountsWhenItIsOpen() {
        asks = true
        mountAt(500)
        select(3); select(4)
        answerDuring(pages = 3) {
            host.navigation.execute(request(NavigationOperation.Push(
                NavigationEntry(NavigationEntryId("one"), NavigationDestinationKey("One"), stack.last().entry.id))))
        }
        val push = outcomes.filterIsInstance<NavigationOutcome.Committed>().map { it.visibleEntry.entryId.value }
        assertTrue("one" in push, "The page above was not reported: $push")
    }

    @Test fun anAnswerWhileThePageAboveClosesCountsWhenItIsClosed() {
        asks = true
        mountAt(500)
        select(3); push("One"); select(4)
        answerDuring(pages = 2) { compose.activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun answerDuring(pages: Int, change: () -> Unit) {
        val old = compose.runOnIdle { host.selection?.id }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread(change)
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread {
            assertNull(host.navigation.visibleEntry)
            host.select(recipe(9))
            questions.single().second(true)
            host.select(recipe(9))
            assertEquals(pages to old, stack.size to host.selection?.id)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, questions.size)
        assertEquals(listOf("recipes", "Recipe 4"), open())
    }

    @Test fun anItemTappedWhileAPageOpensOrClosesDoesNothing() {
        mountAt(500)
        select(3)
        fun tapDuring(change: () -> Unit) {
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread(change)
            compose.mainClock.advanceTimeBy(100)
            compose.runOnUiThread { assertNull(host.navigation.visibleEntry); host.select(recipe(9)) }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
        tapDuring {
            host.navigation.execute(request(NavigationOperation.Push(
                NavigationEntry(NavigationEntryId("one"), NavigationDestinationKey("One"), stack.last().entry.id))))
        }
        assertEquals(listOf("recipes", "Recipe 3", "One"), open())
        tapDuring { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf("recipes", "Recipe 3"), open())
    }

    @Test fun aHostThatLosesTheStackWhileItIsMadeDoesNotFollowIt() {
        mountAt(500)
        select(3)
        val counter = IntArray(1)
        var last: CobraListDetailHost<Key>? = null
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            host.navigation.execute(request(NavigationOperation.Push(
                NavigationEntry(NavigationEntryId("one"), NavigationDestinationKey("One"), stack.last().entry.id))))
            onOutcome = { if (it is NavigationOutcome.Cancelled && last == null) last = makeHost(stack, IntArray(1)) }
            makeHost(stack, counter)
        }
        compose.mainClock.autoAdvance = true
        val before = compose.runOnIdle { assertNotNull(last); counter[0] }
        compose.runOnIdle { stack.removeAt(2) }
        compose.runOnIdle { assertEquals(before, counter[0]); last?.retire() }
    }

    @Test fun aReplacementIsCancelledWhenTheRootChangesMeanwhile() {
        mountAt(500)
        select(3); push("One")
        onOutcome = { if (it is NavigationOutcome.Accepted) shownRoot = root.copy(id = NavigationEntryId("other")) }
        compose.runOnIdle {
            host.navigation.execute(request(NavigationOperation.ReplaceAboveRoot(
                NavigationEntry(NavigationEntryId("A"), NavigationDestinationKey("A"), root.id))))
            assertIs<NavigationOutcome.Cancelled>(outcomes.last())
            shownRoot = root
        }
        assertEquals(listOf("recipes", "Recipe 3", "One"), open())
    }

    @Test fun replacingEverythingAboveTheRootIsOneOperation() {
        mountAt(500)
        fun next(id: String, parent: NavigationEntryId?) = NavigationEntry(NavigationEntryId(id), NavigationDestinationKey(id), parent)
        fun replace(entry: NavigationEntry): NavigationOutcome {
            outcomes.clear()
            val request = compose.runOnIdle { request(NavigationOperation.ReplaceAboveRoot(entry)) }
            compose.runOnIdle { host.navigation.execute(request) }
            compose.waitForIdle()
            val last = outcomes.last()
            if (last is NavigationOutcome.Committed) {
                assertEquals(listOf(NavigationOutcome.Accepted(request.identity), last), outcomes)
                assertEquals(last.visibleEntry, request.committedEntry(last))
            } else assertEquals(1, outcomes.size)
            return last
        }
        assertIs<NavigationOutcome.Committed>(replace(next("A", root.id)))
        shows("Page of A, beside the list: false")
        push("One"); push("Two")
        assertIs<NavigationOutcome.Committed>(replace(next("B", root.id)))
        assertEquals(listOf("recipes", "B"), open())
        assertIs<NavigationOutcome.Rejected>(replace(next("A", root.id)))
        assertIs<NavigationOutcome.Rejected>(replace(next("C", NavigationEntryId("B"))))
        assertIs<NavigationOutcome.Rejected>(replace(next("D", null)))
        assertEquals(listOf("recipes", "B"), open())
    }

    @Test fun aFoldThatSeparatesTheScreenStaysFree() {
        mountAt(1400)
        select(3)
        compose.runOnUiThread {
            fold.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(FoldingFeature(
                activity = compose.activity, center = 700, size = 80,
                state = FoldingFeature.State.HALF_OPENED, orientation = FoldingFeature.Orientation.VERTICAL,
            ))))
        }
        compose.waitForIdle()
        val left = compose.onNodeWithTag("list").getUnclippedBoundsInRoot()
        val right = compose.onNodeWithTag("detail").getUnclippedBoundsInRoot()
        assertTrue(left.right <= 660.dp && right.left >= 740.dp, "The list ends at ${left.right}, the detail starts at ${right.left}")
    }

    @Test fun replaceAboveRootCancelsWithoutMutatingStackOrConsumingEntryIdWhenTargetStopsResolvingInAccepted() {
        mountAt(500)
        select(3); push("One")
        outcomes.clear()
        val replacement = NavigationEntry(NavigationEntryId("A"), NavigationDestinationKey("A"), root.id)
        val replace = compose.runOnIdle { request(NavigationOperation.ReplaceAboveRoot(replacement)) }
        onOutcome = { outcome ->
            if (outcome is NavigationOutcome.Accepted) {
                resolveKey = { key -> if (key.entry.id == replacement.id) null else key.entry }
            }
        }
        compose.runOnIdle { host.navigation.execute(replace) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(replace.identity),
                    NavigationOutcome.Cancelled(replace.identity),
                ),
                outcomes,
            )
            assertEquals(listOf("recipes", "Recipe 3", "One"), stack.map { it.entry.destination.value })
            assertEquals(NavigationEntryAddress(host.navigation.identity, NavigationEntryId("One")), host.navigation.visibleEntries.value)
        }
        // The cancelled entry ID was not consumed and can be used again.
        onOutcome = {}
        resolveKey = { if (it.entry == root) shownRoot else it.entry }
        outcomes.clear()
        val retry = compose.runOnIdle {
            NavigationRequest(
                NavigationRequestIdentity(assertNotNull(host.navigation.visibleEntry), NavigationOperationId("retry-replace-above-root")),
                NavigationOperation.ReplaceAboveRoot(replacement),
            )
        }
        compose.runOnIdle { host.navigation.execute(retry) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(retry.identity),
                    NavigationOutcome.Committed(retry.identity, NavigationEntryAddress(host.navigation.identity, replacement.id)),
                ),
                outcomes,
            )
            assertEquals(listOf("recipes", "A"), stack.map { it.entry.destination.value })
        }
        shows("Page of A, beside the list: false")
    }

    @Test fun showsListAndDetailBecomesFalseWhenCobraListDetailLeavesComposition() {
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        shows("Page of Recipe 3, beside the list: true")
        compose.runOnIdle { showListDetail.value = false }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
    }

    @Test fun showsListAndDetailBecomesFalseWhenLeavingCompositionEvenWithPausedHostClock() {
        val pausedClock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = awaitCancellation()
        }
        val pausedScope = CoroutineScope(Job() + Dispatchers.Main.immediate + pausedClock)
        ownScope = pausedScope
        try {
            mountAt(1000)
            select(3)
            compose.runOnIdle { assertTrue(host.showsListAndDetail) }
            compose.mainClock.autoAdvance = false
            try {
                compose.runOnUiThread {
                    showListDetail.value = false
                    Snapshot.sendApplyNotifications()
                }
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                isGone("Recipe 0")
                compose.runOnUiThread { assertFalse(host.showsListAndDetail) }
            } finally {
                compose.mainClock.autoAdvance = true
            }
        } finally {
            pausedScope.cancel()
        }
    }

    @Test fun showsListAndDetailBecomesFalseAndStaysFalseAfterRetireWhileComposed() {
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        compose.runOnIdle { host.retire() }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
        resize(1100)
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
    }

    @Test fun showsListAndDetailBecomesFalseAndStaysFalseAfterOwnerDestroyWhileComposed() {
        val registry = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { registry.lifecycle.currentState = Lifecycle.State.RESUMED }
        ownOwner = registry
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        compose.runOnIdle { registry.lifecycle.currentState = Lifecycle.State.DESTROYED }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
        resize(1100)
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
    }

    @Test fun showsListAndDetailBecomesFalseAndStaysFalseAfterSuccessorTakesStackWhileComposed() {
        mountAt(1000)
        select(3)
        val old = host
        compose.runOnIdle { assertTrue(old.showsListAndDetail) }
        val successor = compose.runOnIdle { makeHost(stack, IntArray(1)) }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(old.showsListAndDetail) }
        resize(1100)
        compose.runOnIdle { assertFalse(old.showsListAndDetail) }
        compose.runOnIdle { successor.retire() }
    }

    @Test fun showsListAndDetailStaysTrueWhenCobraListDetailMovesCallSitesInOneRecompositionAtWideWidth() {
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        shows("Page of Recipe 3, beside the list: true")
        val observed = mutableListOf<Boolean>()
        val observer = Snapshot.registerApplyObserver { _, _ -> observed += host.showsListAndDetail }
        try {
            compose.runOnIdle { layoutSlot.value = 1 }
            compose.waitForIdle()
            compose.runOnIdle { assertTrue(host.showsListAndDetail) }
            shows("Page of Recipe 3, beside the list: true")

            // Moving into a subcomposition (BoxWithConstraints) forgets the old call site during
            // composition and composes the replacement during measurement in the same frame.
            compose.runOnIdle { layoutSlot.value = 2 }
            compose.waitForIdle()
            compose.runOnIdle { assertTrue(host.showsListAndDetail) }
            shows("Page of Recipe 3, beside the list: true")
        } finally {
            observer.dispose()
        }
        assertTrue(observed.none { !it }, "showsListAndDetail briefly became false during handoff: $observed")
        assertTrue(
            observedBeforeSubcompose.isNotEmpty() && observedBeforeSubcompose.all { it },
            "showsListAndDetail was false before BoxWithConstraints subcomposed: $observedBeforeSubcompose",
        )
    }

    @Test fun showsListAndDetailStaysTrueAcrossSubcompositionMoveWithUnconfinedHostScope() {
        val unconfined = CoroutineScope(Job() + Dispatchers.Unconfined)
        ownScope = unconfined
        try {
            mountAt(1000)
            select(3)
            compose.runOnIdle { assertTrue(host.showsListAndDetail) }
            val observed = mutableListOf<Boolean>()
            val observer = Snapshot.registerApplyObserver { _, _ -> observed += host.showsListAndDetail }
            try {
                compose.runOnIdle { layoutSlot.value = 2 }
                compose.waitForIdle()
                compose.runOnIdle { assertTrue(host.showsListAndDetail) }
                shows("Page of Recipe 3, beside the list: true")
            } finally {
                observer.dispose()
            }
            assertTrue(observed.none { !it }, "showsListAndDetail briefly became false during unconfined handoff: $observed")
            assertTrue(
                observedBeforeSubcompose.isNotEmpty() && observedBeforeSubcompose.all { it },
                "showsListAndDetail was false before BoxWithConstraints subcomposed with unconfined scope: $observedBeforeSubcompose",
            )
        } finally {
            unconfined.cancel()
        }
    }

    @Test fun showsListAndDetailStaysTrueAcrossSubcompositionMoveWhileNarrowMountRemainsComposed() {
        showSecondaryNarrowMount.value = true
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        val observed = mutableListOf<Boolean>()
        val observer = Snapshot.registerApplyObserver { _, _ -> observed += host.showsListAndDetail }
        try {
            compose.runOnIdle {
                secondaryNarrowTick.value++
                layoutSlot.value = 2
            }
            compose.waitForIdle()
            compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        } finally {
            observer.dispose()
        }
        assertTrue(observed.none { !it }, "showsListAndDetail briefly became false during narrow+wide handoff: $observed")
        assertTrue(
            observedBeforeSubcompose.isNotEmpty() && observedBeforeSubcompose.all { it },
            "showsListAndDetail was false before BoxWithConstraints subcomposed with narrow sibling: $observedBeforeSubcompose",
        )
    }

    @Test fun showsListAndDetailBecomesFalseWhenCobraListDetailMovesCallSitesAcrossBreakpointInOneFrame() {
        mountAt(1000)
        select(3)
        compose.runOnIdle { assertTrue(host.showsListAndDetail) }
        shows("Page of Recipe 3, beside the list: true")
        compose.runOnIdle {
            width.value = 500.dp
            layoutSlot.value = 1
        }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(host.showsListAndDetail) }
        shows("Page of Recipe 3, beside the list: false")
    }

    @Test fun backInANarrowWindowClosesPagesAboveTheDetailOneByOne() {
        mountAt(500)
        select(3)
        push("One"); push("Two")
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3", "One"), open())
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        shows("Above: One")
        systemBack()
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        shows("Page of Recipe 3, beside the list: false")
        systemBack()
        assertEquals(listOf("recipes"), open())
        assertNull(compose.runOnIdle { host.selection })
    }

    @Test fun onSelectionChangeFiresAfterAcceptedAndBeforeCommitted() {
        mountAt(1000)
        val events = mutableListOf<String>()
        onOutcome = { outcome ->
            when (outcome) {
                is NavigationOutcome.Accepted -> events += "Accepted"
                is NavigationOutcome.Committed -> events += "Committed"
                else -> events += outcome::class.simpleName.orEmpty()
            }
        }
        onSelection = { entry -> events += "selection:${entry?.destination?.value}" }
        select(3)
        assertEquals(listOf("Accepted", "selection:Recipe 3", "Committed"), events)
        events.clear()
        select(4)
        assertEquals(listOf("Accepted", "selection:Recipe 4", "Committed"), events)
    }

    @Test fun mayLeaveDetailReceivesVisiblePageAboveDetailAndRefusalChangesNothing() {
        asks = true
        mountAt(1000)
        select(3)
        push("One")
        val visibleAbove = compose.runOnIdle { assertNotNull(host.navigation.visibleEntry) }
        assertEquals(NavigationEntryId("One"), visibleAbove.entryId)
        select(4)
        assertEquals(visibleAbove, questions.single().first)
        answer(false)
        assertEquals(listOf("recipes", "Recipe 3", "One"), open())
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        assertEquals(listOf<String?>("Recipe 3"), selections)
        shows("Above: One")
    }

    @Test fun aFoldInANarrowWindowLetsTheSinglePageFillTheWindow() {
        mountAt(700)
        select(3)
        compose.runOnUiThread {
            fold.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(FoldingFeature(
                activity = compose.activity, center = 350, size = 40,
                state = FoldingFeature.State.HALF_OPENED, orientation = FoldingFeature.Orientation.VERTICAL,
            ))))
        }
        compose.waitForIdle()
        isGone("Recipe 0")
        val bounds = compose.onNodeWithTag("detail").getUnclippedBoundsInRoot()
        assertEquals(0.dp, bounds.left)
        assertEquals(700.dp, bounds.right)
    }

    @Test fun reusingTheLiveHostsMountIdIsRefusedWithoutChangingStackOrSelection() {
        mountAt(1000)
        select(3)
        val liveIdentity = host.navigation.identity
        compose.runOnIdle {
            assertFailsWith<IllegalArgumentException> {
                CobraListDetailHost(
                    identity = liveIdentity,
                    backStack = stack,
                    owner = owner,
                    scope = scope,
                    resolve = { it.entry },
                    key = ::Key,
                )
            }
        }
        assertEquals(listOf("recipes", "Recipe 3"), open())
        assertEquals("Recipe 3", compose.runOnIdle { host.selection?.destination?.value })
        shows("Page of Recipe 3, beside the list: true")
    }
}
