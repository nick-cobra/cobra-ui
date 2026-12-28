package cobra.navigation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class AndroidNav3NavigationHostJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val identity = NavigationHostId(NavigationContextId("tasks"), NavigationMountId("first"))
    private val root = NavigationEntry(NavigationEntryId("list"), NavigationDestinationKey("list"), null)
    private val detail = NavigationEntry(NavigationEntryId("task-a"), NavigationDestinationKey("detail"), root.id)
    private val outcomes = mutableListOf<NavigationOutcome>()
    private lateinit var host: AndroidNav3NavigationHost<Key>
    private lateinit var stack: NavBackStack<Key>
    private data class Key(val entry: NavigationEntry) : NavKey

    private var receive: (NavigationOutcome) -> Unit = outcomes::add
    private var resolveKey: (Key) -> NavigationEntry? = { it.entry }
    private var makeKey: (NavigationEntry) -> Key = ::Key
    private var backPolicy: (() -> Unit)? = null
    private var pageBackHandler: @Composable (Key) -> Unit = {}
    private val generation = mutableStateOf(0)
    private val title = mutableStateOf("Exact task detail")
    private val adoptedHost = mutableStateOf<AndroidNav3NavigationHost<Key>?>(null)
    private lateinit var containingOwner: LifecycleOwner
    private lateinit var containingScope: CoroutineScope

    private fun mount() {
        compose.setContent {
            stack = remember { NavBackStack(Key(root)) }
            val owner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            containingOwner = owner
            containingScope = scope
            val mount = if (generation.value == 0) {
                identity
            } else {
                identity.copy(mountId = NavigationMountId("successor-${generation.value}"))
            }
            val initialHost = remember(stack, generation.value) {
                AndroidNav3NavigationHost(
                    mount,
                    stack,
                    owner,
                    scope,
                    { receive(it) },
                    { resolveKey(it) },
                    { makeKey(it) }
                )
            }
            host = adoptedHost.value ?: initialHost
            val entries = rememberDecoratedNavEntries(
                entries = host.entries {
                    Text(if (it.entry.id == root.id) "Retained Tasks" else title.value)
                    pageBackHandler(it)
                },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator())
            )
            NavDisplay(entries = entries, onBack = backPolicy ?: host::onBack)
            val mountedHost = host
            DisposableEffect(mountedHost) { onDispose { mountedHost.retire() } }
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }
    private fun request(source: NavigationEntryId, op: NavigationOperation, id: String) = NavigationRequest(
        NavigationRequestIdentity(NavigationEntryAddress(identity, source), NavigationOperationId(id)),
        op,
    )

    @Test fun anActiveSuccessorCannotReuseItsPredecessorsMountOrAdmitItsOldAddress() {
        mount()
        val predecessor = host
        val exactRoot = stack.single()
        val oldRequest = request(root.id, NavigationOperation.Push(detail), "captured-before-successor")
        val recycled = listOf(
            identity,
            identity.copy(contextId = NavigationContextId("different-context")),
            identity.copy(tab = NavigationTabKey("different-tab"))
        )
        recycled.forEach { reused ->
            var resolverCalls = 0
            var candidate: AndroidNav3NavigationHost<Key>? = null
            var refusal: Throwable? = null
            compose.runOnIdle {
                try {
                    candidate = AndroidNav3NavigationHost(
                        reused, stack, containingOwner, containingScope,
                        outcomes::add, {
                            resolverCalls++
                            it.entry
                        }, ::Key
                    )
                } catch (error: IllegalArgumentException) {
                    refusal = error
                }
            }
            candidate?.let { admitted ->
                compose.runOnIdle { adoptedHost.value = admitted }
                compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
                compose.runOnIdle { admitted.execute(oldRequest) }
                compose.waitForIdle()
                compose.runOnIdle {
                    assertEquals(
                        listOf<NavigationOutcome>(NavigationOutcome.Rejected(oldRequest.identity)),
                        outcomes,
                        "A rendered same-mount successor must not admit the predecessor's captured address"
                    )
                }
            }
            compose.runOnIdle {
                assertIs<IllegalArgumentException>(refusal, "A known active mount cannot be recycled")
                assertEquals(0, resolverCalls, "Refuse before consulting the candidate's caller state")
                assertSame(predecessor, host)
                assertSame(exactRoot, stack.single())
                assertEquals(NavigationEntryAddress(identity, root.id), predecessor.visibleEntries.value)
                assertTrue(outcomes.isEmpty())
            }
        }
        compose.runOnIdle { predecessor.execute(oldRequest) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle { predecessor.onBack() }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        compose.runOnIdle { assertSame(exactRoot, stack.single()) }
        assertResolverReentryPreservesItsAdmittedOwner()
    }

    private fun assertResolverReentryPreservesItsAdmittedOwner() {
        val next = identity.copy(mountId = NavigationMountId("resolver-successor"))
        var inner: AndroidNav3NavigationHost<Key>? = null
        var outer: AndroidNav3NavigationHost<Key>? = null
        var refusal: Throwable? = null
        val captured = request(root.id, NavigationOperation.Push(detail), "inner-owner-address")
            .let { it.copy(identity = it.identity.copy(source = it.identity.source.copy(host = next))) }
        compose.runOnIdle {
            outcomes.clear()
            try {
                outer = AndroidNav3NavigationHost(
                    next, stack, containingOwner, containingScope, outcomes::add,
                    { actual ->
                        if (inner == null) {
                            inner = AndroidNav3NavigationHost(
                                next, stack, containingOwner,
                                containingScope, outcomes::add, { it.entry }, ::Key
                            )
                        }
                        actual.entry
                    }, ::Key
                )
            } catch (error: IllegalArgumentException) {
                refusal = error
            }
            adoptedHost.value = outer ?: checkNotNull(inner)
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        outer?.let { stolen ->
            compose.runOnIdle { stolen.execute(captured) }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(
                    listOf<NavigationOutcome>(NavigationOutcome.Rejected(captured.identity)),
                    outcomes,
                    "Resolver reentry cannot transfer the inner owner's address to the outer candidate"
                )
            }
        }
        compose.runOnIdle {
            assertIs<IllegalArgumentException>(refusal)
            assertSame(inner, host)
            assertEquals(NavigationEntryAddress(next, root.id), checkNotNull(inner).visibleEntry)
            checkNotNull(inner).execute(captured)
        }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                NavigationOutcome.Committed(captured.identity, NavigationEntryAddress(next, detail.id)),
                outcomes.last()
            )
        }
    }

    @Test fun pushAndPopReachTheExactRenderedReceivingEntry() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            host.execute(push)
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
            assertNull(host.visibleEntry)
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertIs<NavigationOutcome.Accepted>(outcomes.first())
            assertEquals(
                NavigationOutcome.Committed(push.identity, NavigationEntryAddress(identity, detail.id)),
                outcomes.last()
            )
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
        }
        val pop = request(detail.id, NavigationOperation.Pop(root.id), "pop")
        compose.runOnIdle { host.execute(pop) }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(root, stack.last().entry)
            assertEquals(
                NavigationOutcome.Committed(pop.identity, NavigationEntryAddress(identity, root.id)),
                outcomes.last()
            )
            assertEquals(NavigationEntryAddress(identity, root.id), host.visibleEntry)
        }
    }

    @Test fun retirementFromPendingVisibilityCannotPublishALateAcceptance() {
        mount()
        val observing = CoroutineScope(Job() + Dispatchers.Unconfined)
        val push = request(root.id, NavigationOperation.Push(detail), "retire-on-pending")
        observing.launch(start = CoroutineStart.UNDISPATCHED) {
            host.visibleEntries.collect { if (it == null) host.retire() }
        }
        try {
            compose.runOnIdle { host.execute(push) }
            compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(push.identity)), outcomes)
                assertEquals(listOf(root), stack.map { it.entry })
                assertNull(host.visibleEntries.value)
            }
        } finally {
            observing.cancel()
        }
    }

    @Test fun callbacksObservePendingAndCommittedVisibilityInTheSameExecution() {
        mount()
        val callbacks = mutableListOf<Triple<NavigationOutcome, NavigationEntryAddress?, NavigationEntryAddress?>>()
        receive = { outcome ->
            callbacks += Triple(outcome, host.visibleEntries.value, host.visibleEntry)
            outcomes += outcome
        }
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "visible-callbacks")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertIs<NavigationOutcome.Accepted>(callbacks.first().first)
            assertNull(callbacks.first().second)
            assertNull(callbacks.first().third, "visibleEntry must agree with visibleEntries.value inside Accepted")
            val committed = assertIs<NavigationOutcome.Committed>(callbacks.last().first)
            assertEquals(committed.visibleEntry, callbacks.last().second)
            assertEquals(committed.visibleEntry, callbacks.last().third)
        }
    }

    @Test fun observableVisibilityFollowsTheActualRenderedEntryAndRetirement() {
        mount()
        compose.runOnIdle {
            assertEquals(NavigationEntryAddress(identity, root.id), host.visibleEntries.value)
        }
        val push = request(root.id, NavigationOperation.Push(detail), "observed-push")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            host.execute(push)
            assertNull(host.visibleEntries.value)
            assertIs<NavigationOutcome.Accepted>(outcomes.last())
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntries.value)
            assertIs<NavigationOutcome.Committed>(outcomes.last())
            host.retire()
            assertNull(host.visibleEntries.value)
        }
    }

    @Test fun replaceRetainsTheExactParentAndRejectsTheReplacedSourceAndDuplicateOperation() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "open")
        compose.runOnIdle { host.execute(push) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val replacement = detail.copy(id = NavigationEntryId("second-detail"))
        val replace = request(detail.id, NavigationOperation.Replace(replacement), "replace")
        compose.runOnIdle { host.execute(replace) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(root, replacement), stack.map { it.entry })
            assertEquals(
                NavigationOutcome.Committed(replace.identity, NavigationEntryAddress(identity, replacement.id)),
                outcomes.last()
            )
            host.execute(request(detail.id, NavigationOperation.Pop(root.id), "stale"))
            assertIs<NavigationOutcome.Rejected>(outcomes.last())
            host.execute(request(replacement.id, NavigationOperation.Pop(root.id), "back"))
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        compose.runOnIdle {
            host.execute(push)
            assertIs<NavigationOutcome.Rejected>(outcomes.last())
            host.execute(request(root.id, NavigationOperation.Push(detail), "reused-entry"))
            assertIs<NavigationOutcome.Rejected>(outcomes.last())
            assertEquals(listOf(root), stack.map { it.entry })
        }
    }

    @Test fun foreignSourceWrongParentDuplicateEntryAndRootReplacementCannotChangeTheDisplay() {
        mount()
        val invalid = listOf(
            request(root.id, NavigationOperation.Push(detail.copy(parentId = null)), "wrong-parent"),
            request(root.id, NavigationOperation.Push(detail.copy(id = root.id)), "duplicate-entry"),
            request(root.id, NavigationOperation.Replace(detail.copy(parentId = null)), "replace-root"),
            request(root.id, NavigationOperation.Pop(root.id), "pop-root"),
            request(NavigationEntryId("foreign"), NavigationOperation.Push(detail), "foreign-source"),
            request(root.id, NavigationOperation.Push(detail), "foreign-host").let {
                it.copy(
                    identity = it.identity.copy(
                        source = it.identity.source.copy(host = identity.copy(mountId = NavigationMountId("other")))
                    )
                )
            },
        )
        compose.runOnIdle {
            invalid.forEach(host::execute)
            assertEquals<List<NavigationOutcome>>(invalid.map { NavigationOutcome.Rejected(it.identity) }, outcomes)
            assertEquals(listOf(root), stack.map { it.entry })
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun acceptedIsNotCommittedAndPendingRequestsCannotRaceTheRenderedTransition() {
        mount()
        compose.mainClock.autoAdvance = false
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        compose.runOnIdle {
            host.execute(push)
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
            host.execute(request(detail.id, NavigationOperation.Pop(root.id), "racing-pop"))
            assertIs<NavigationOutcome.Rejected>(outcomes.last())
            assertTrue(outcomes.none { it is NavigationOutcome.Committed })
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(outcomes.none { it is NavigationOutcome.Committed }) }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle { assertIs<NavigationOutcome.Committed>(outcomes.last()) }
    }

    @Test fun acceptedCallbackRedirectCancelsWithoutOverwritingTheCallersActualStack() {
        mount()
        val external = Key(detail.copy(id = NavigationEntryId("external")))
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Accepted) stack.add(external)
        }
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        compose.runOnIdle { host.execute(push) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(stack.last() === external)
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity)
                ),
                outcomes
            )
        }
    }

    @Test fun keyFactoryRedirectIsRejectedBeforeAdmission() {
        mount()
        val external = Key(detail.copy(id = NavigationEntryId("external")))
        makeKey = { entry ->
            stack.add(external)
            Key(entry)
        }
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        compose.runOnIdle { host.execute(push) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(stack.last() === external)
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(push.identity)), outcomes)
        }
    }

    @Test fun replaceAcceptedRedirectCancelsWithoutOverwritingTheCallersActualStack() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "open")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val external = Key(detail.copy(id = NavigationEntryId("external-replacement")))
        val replacement = detail.copy(id = NavigationEntryId("requested-replacement"))
        val replace = request(detail.id, NavigationOperation.Replace(replacement), "replace-redirect")
        compose.runOnIdle { outcomes.clear() }
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Accepted) stack[stack.lastIndex] = external
        }
        compose.runOnIdle { host.execute(replace) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertSame(external, stack.last())
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(replace.identity),
                    NavigationOutcome.Cancelled(replace.identity)
                ),
                outcomes
            )
            assertNull(host.visibleEntry)
            host.retire()
            assertSame(external, stack.last())
        }
    }

    @Test fun replaceKeyFactoryRedirectIsRejectedBeforeAdmission() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "open")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val external = Key(detail.copy(id = NavigationEntryId("external-key-factory")))
        val replacement = detail.copy(id = NavigationEntryId("requested-replacement"))
        val replace = request(detail.id, NavigationOperation.Replace(replacement), "factory-redirect")
        compose.runOnIdle { outcomes.clear() }
        makeKey = { entry ->
            stack[stack.lastIndex] = external
            Key(entry)
        }
        compose.runOnIdle { host.execute(replace) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertSame(external, stack.last())
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(replace.identity)), outcomes)
            assertNull(host.visibleEntry)
        }
    }

    @Test fun unrecognisedPushAndReplaceTargetKeysAreRejectedBeforeAdmission() {
        mount()
        val replacement = detail.copy(id = NavigationEntryId("replacement"))
        listOf(NavigationOperation.Push(detail), NavigationOperation.Replace(replacement)).forEach { operation ->
            val target = when (operation) {
                is NavigationOperation.Push -> operation.entry
                is NavigationOperation.Replace -> operation.entry
                else -> error("Only target-producing operations belong in this corpus")
            }
            val source = stack.last()
            listOf(false, true).forEach { mismatched ->
                val invalid = request(source.entry.id, operation, "unrecognised-${target.id.value}-$mismatched")
                resolveKey = { key ->
                    if (key.entry.id != target.id) {
                        key.entry
                    } else if (mismatched) {
                        key.entry.copy(destination = NavigationDestinationKey("different-target"))
                    } else {
                        null
                    }
                }
                compose.runOnIdle {
                    outcomes.clear()
                    host.execute(invalid)
                    assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(invalid.identity)), outcomes)
                    assertSame(source, stack.last())
                    assertEquals(NavigationEntryAddress(identity, source.entry.id), host.visibleEntry)
                    resolveKey = { it.entry }
                }
            }
            val fresh = request(source.entry.id, operation, "valid-${target.id.value}")
            compose.runOnIdle { host.execute(fresh) }
            compose.onNodeWithText("Exact task detail").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(
                    NavigationOutcome.Committed(fresh.identity, NavigationEntryAddress(identity, target.id)),
                    outcomes.last()
                )
                assertEquals(target, stack.last().entry)
            }
        }
        compose.runOnIdle { host.onBack() }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun retirementDuringAcceptanceCancelsBeforeAnyCallbackCanNavigateAgain() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        val nested = request(root.id, NavigationOperation.Push(detail.copy(id = NavigationEntryId("nested"))), "nested")
        receive = { outcome ->
            outcomes.add(outcome)
            when (outcome) {
                is NavigationOutcome.Accepted -> host.retire()
                is NavigationOutcome.Cancelled -> host.execute(nested)
                else -> Unit
            }
        }
        compose.runOnIdle {
            host.execute(push)
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity),
                    NavigationOutcome.Rejected(nested.identity)
                ),
                outcomes
            )
            assertEquals(listOf(root), stack.map { it.entry })
            assertNull(host.visibleEntry)
        }
    }

    @Test fun titleRecompositionRetainsTheEntryAndNativeBackReturnsToItsOriginalParent() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "push")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        lateinit var original: Key
        compose.runOnIdle {
            original = stack.last()
            title.value = "Saved task title"
        }
        compose.onNodeWithText("Saved task title").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(stack.last() === original)
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
            host.onBack()
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(
                NavigationEntryAddress(identity, root.id),
                (outcomes.last() as NavigationOutcome.Committed).visibleEntry
            )
        }
    }

    @Test fun successorAdoptsTheActualStackAndTheRetiredHostCannotActOnIt() {
        mount()
        val old = host
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            old.execute(push)
            generation.value += 1
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(host !== old)
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity)
                ),
                outcomes
            )
            assertNull(old.visibleEntry)
            val pop = request(detail.id, NavigationOperation.Pop(root.id), "old-pop")
            old.execute(pop)
            assertEquals(NavigationOutcome.Rejected(pop.identity), outcomes.last())
            host.execute(pop)
            assertEquals(
                NavigationOutcome.Rejected(pop.identity),
                outcomes.last(),
                "The new mount rejects an old mount's address"
            )
            assertEquals(NavigationEntryAddress(host.identity, detail.id), host.visibleEntry)
            host.onBack()
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun cancelledPredictiveBackRetainsItsExactSourceAndCompletionCommitsOnlyTheParent() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "push")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val dispatcher = compose.activity.onBackPressedDispatcher
        val exact = stack.last()
        compose.runOnIdle { outcomes.clear() }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 100f, .35f, BackEventCompat.EDGE_LEFT))
        }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread {
            assertTrue(stack.last() === exact)
            assertTrue(outcomes.none { it is NavigationOutcome.Committed })
            dispatcher.dispatchOnBackCancelled()
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(stack.last() === exact)
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
            assertTrue(outcomes.isEmpty(), "A cancelled Nav3 gesture invokes no permitted outer pop")
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(180f, 100f, .75f, BackEventCompat.EDGE_LEFT))
        }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, outcomes.size)
            val admitted = assertIs<NavigationOutcome.Accepted>(outcomes.first())
            assertEquals(
                NavigationOutcome.Committed(admitted.request, NavigationEntryAddress(identity, root.id)),
                outcomes.last()
            )
        }
    }

    @Test fun backgroundingTheActivityKeepsTheExactEntryWithoutPublishingAnOutcome() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "open")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val exact = compose.runOnIdle {
            outcomes.clear()
            stack.last()
        }

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(stack.last() === exact)
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
            assertTrue(outcomes.isEmpty(), "Lifecycle changes must not publish a navigation outcome")
        }
    }

    @Test fun callerRebindingAnEntryIdCannotGiveAnUnrecognisedKeyStaleSourceAuthority() {
        mount()
        compose.runOnIdle { host.execute(request(root.id, NavigationOperation.Push(detail), "open")) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val rebound = Key(detail.copy(destination = NavigationDestinationKey("external-content")))
        compose.runOnIdle {
            stack[stack.lastIndex] = rebound
            outcomes.clear()
        }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        val stale = request(detail.id, NavigationOperation.Pop(root.id), "stale-address")
        compose.runOnIdle {
            host.execute(stale)
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(stale.identity)), outcomes)
            assertTrue(stack.last() === rebound)
        }
    }

    @Test fun retiredHostRejectsLateRequestsWithoutAccessingItsDisposedCallerResolver() {
        mount()
        val late = request(root.id, NavigationOperation.Push(detail), "late")
        compose.runOnIdle {
            host.retire()
            resolveKey = { error("The retired caller has disposed its route state") }
            host.execute(late)
            host.onBack()
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Rejected(late.identity)), outcomes)
            assertEquals(listOf(root), stack.map { it.entry })
            assertNull(host.visibleEntry)
        }
    }

    @Test fun aDestroyedContainingOwnerCannotAcquireTheStackOrReadCallerRouteState() {
        mount()
        val destroyedOwner = compose.activity
        compose.activityRule.scenario.close()
        compose.runOnUiThread {
            val job = Job()
            try {
                assertFailsWith<IllegalArgumentException> {
                    AndroidNav3NavigationHost(
                        identity,
                        stack,
                        destroyedOwner,
                        CoroutineScope(job + Dispatchers.Main.immediate),
                        outcomes::add,
                        { error("A destroyed owner must be rejected before route lookup") },
                        ::Key
                    )
                }
            } finally { job.cancel() }
        }
    }

    /** Executes [request] and stops 200 ms later, while its page is still opening or closing. */
    private fun executeUntilMidTransition(request: NavigationRequest) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { host.execute(request) }
        advanceToMidTransition(request.identity)
    }

    private fun advanceToMidTransition(operation: NavigationRequestIdentity) {
        // Compose hears of the stack change through the main looper, which the test clock does not run.
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        // Both pages of the transition are on the screen.
        compose.onAllNodes(hasText("Retained Tasks") or hasText("Exact task detail")).assertCountEquals(2)
        compose.runOnIdle {
            assertTrue(NavigationOutcome.Accepted(operation) in outcomes)
            assertTrue(outcomes.none { it is NavigationOutcome.Committed && it.request == operation })
        }
    }

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun settle() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    /** Settles [entries] over the root, each on top of the one before, and forgets their outcomes. */
    private fun settleOverRoot(vararg entries: NavigationEntry) {
        entries.forEach { entry ->
            compose.runOnIdle {
                host.execute(request(requireNotNull(entry.parentId), NavigationOperation.Push(entry), "open-${entry.id.value}"))
            }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(NavigationEntryAddress(identity, entry.id), host.visibleEntry) }
        }
        compose.runOnIdle { outcomes.clear() }
    }

    /** One accepted operation of a user's Back from [source], which ends as committed on [parent]. */
    private fun assertCommittedPop(actual: List<NavigationOutcome>, source: NavigationEntry, parent: NavigationEntry) {
        val accepted = assertIs<NavigationOutcome.Accepted>(actual.first())
        assertEquals(NavigationEntryAddress(identity, source.id), accepted.request.source)
        assertEquals(
            listOf(accepted, NavigationOutcome.Committed(accepted.request, NavigationEntryAddress(identity, parent.id))),
            actual
        )
    }

    /** To call in the same main-thread block as the Back: the pop is accepted and the stack has changed already. */
    private fun assertReplacedAtOnce(replaced: NavigationRequestIdentity, source: NavigationEntry, vararg left: NavigationEntry) {
        assertEquals(left.toList(), stack.map { it.entry })
        assertEquals(listOf(NavigationOutcome.Accepted(replaced), NavigationOutcome.Cancelled(replaced)), outcomes.take(2))
        assertTrue(outcomes.size > 2, "No pop in the same call: $outcomes")
        val pop = assertIs<NavigationOutcome.Accepted>(outcomes[2]).request
        assertEquals(NavigationEntryAddress(identity, source.id), pop.source)
        assertNotEquals(replaced.operationId, pop.operationId, "The pop has its own operation ID")
    }

    @Test fun backDuringAPushLeavesTheNewPageAtOnceAndPublishesOnlyTheSettledRoot() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        val visible = mutableListOf<NavigationEntryAddress?>()
        val visibleAtEachOutcome = mutableListOf<NavigationEntryAddress?>()
        receive = { outcome ->
            outcomes.add(outcome)
            visibleAtEachOutcome.add(host.visibleEntries.value)
        }
        val observing = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            compose.mainClock.autoAdvance = false
            compose.runOnIdle {
                observing.launch(start = CoroutineStart.UNDISPATCHED) { host.visibleEntries.collect(visible::add) }
                host.execute(push)
            }
            advanceToMidTransition(push.identity)
            compose.runOnUiThread {
                pressBack()
                assertReplacedAtOnce(push.identity, detail, root)
                assertEquals(3, outcomes.size, "The parent has not settled yet: $outcomes")
            }
            settle()
            compose.runOnIdle {
                assertEquals(listOf(root), stack.map { it.entry })
                assertEquals(
                    listOf(NavigationOutcome.Accepted(push.identity), NavigationOutcome.Cancelled(push.identity)),
                    outcomes.take(2)
                )
                assertCommittedPop(outcomes.drop(2), detail, root)
                val settledRoot = NavigationEntryAddress(identity, root.id)
                assertEquals(listOf(settledRoot, null, settledRoot), visible)
                assertEquals(listOf(null, null, null, NavigationEntryAddress(identity, root.id)), visibleAtEachOutcome)
            }
            compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
            compose.onNodeWithText("Exact task detail").assertDoesNotExist()
            // The cancelled page was on the screen, so its entry ID is used.
            val again = request(root.id, NavigationOperation.Push(detail), "push-again")
            compose.runOnIdle {
                host.execute(again)
                assertEquals(NavigationOutcome.Rejected(again.identity), outcomes.last())
            }
            val renewed = detail.copy(id = NavigationEntryId("task-a-again"))
            val withNewId = request(root.id, NavigationOperation.Push(renewed), "push-with-a-new-id")
            compose.runOnIdle { host.execute(withNewId) }
            settle()
            compose.runOnIdle {
                assertEquals(
                    NavigationOutcome.Committed(withNewId.identity, NavigationEntryAddress(identity, renewed.id)),
                    outcomes.last()
                )
            }
        } finally {
            observing.cancel()
        }
    }

    @Test fun twoQuickBacksGoBackTwoLevels() {
        mount()
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        settleOverRoot(detail, editor)
        compose.mainClock.autoAdvance = false
        pressBack()
        val first = compose.runOnIdle { assertIs<NavigationOutcome.Accepted>(outcomes.single()).request }
        advanceToMidTransition(first)
        compose.runOnUiThread {
            pressBack()
            assertReplacedAtOnce(first, detail, root)
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(NavigationEntryAddress(identity, editor.id), first.source)
            assertEquals(listOf(NavigationOutcome.Accepted(first), NavigationOutcome.Cancelled(first)), outcomes.take(2))
            assertCommittedPop(outcomes.drop(2), detail, root)
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun backDuringAReplacementReturnsToTheParent() {
        mount()
        settleOverRoot(detail)
        val replacement = detail.copy(id = NavigationEntryId("replacement"))
        val replace = request(detail.id, NavigationOperation.Replace(replacement), "replace")
        executeUntilMidTransition(replace)
        compose.runOnUiThread {
            pressBack()
            assertReplacedAtOnce(replace.identity, replacement, root)
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(
                listOf(NavigationOutcome.Accepted(replace.identity), NavigationOutcome.Cancelled(replace.identity)),
                outcomes.take(2)
            )
            assertCommittedPop(outcomes.drop(2), replacement, root)
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun backDuringAPopToTheRootLeavesTheRootAndThatPopAlone() {
        mount()
        settleOverRoot(detail)
        val pop = request(detail.id, NavigationOperation.Pop(root.id), "pop")
        executeUntilMidTransition(pop)
        compose.runOnIdle { host.onBack() }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertCommittedPop(outcomes, detail, root)
            assertEquals(pop.identity, assertIs<NavigationOutcome.Accepted>(outcomes.first()).request)
        }
    }

    @Test fun backBeforeTheNewPageIsDrawnReturnsToItsParent() {
        mount()
        settleOverRoot(detail)
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        val push = request(detail.id, NavigationOperation.Push(editor), "push")
        compose.runOnIdle {
            host.execute(push)
            host.onBack()
            assertReplacedAtOnce(push.identity, editor, root, detail)
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(
                listOf(NavigationOutcome.Accepted(push.identity), NavigationOutcome.Cancelled(push.identity)),
                outcomes.take(2)
            )
            assertCommittedPop(outcomes.drop(2), editor, detail)
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
        }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
    }

    @Test fun aBackWithNothingPendingCannotPopAPageThatIsNotDrawn() {
        mount()
        settleOverRoot(detail)
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        val push = request(detail.id, NavigationOperation.Push(editor), "push")
        // Nothing is pending inside Cancelled, and the editor has not been drawn.
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Cancelled) host.onBack()
        }
        compose.runOnIdle {
            host.execute(push)
            host.onBack()
        }
        settle()
        compose.runOnIdle {
            assertEquals(
                listOf(NavigationOutcome.Accepted(push.identity), NavigationOutcome.Cancelled(push.identity)),
                outcomes.take(2)
            )
            val refused = assertIs<NavigationOutcome.Rejected>(outcomes[2]).request
            assertEquals(NavigationEntryAddress(identity, editor.id), refused.source)
            assertCommittedPop(outcomes.drop(3), editor, detail)
            assertEquals(listOf(root, detail), stack.map { it.entry })
        }
    }

    /** Sends Back during a push, runs [change] inside its Cancelled callback and expects no pop. */
    private fun assertCancelledCallbackStopsTheBack(change: () -> Unit) {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Cancelled) change()
        }
        executeUntilMidTransition(push)
        pressBack()
        settle()
        compose.runOnIdle {
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity)
                ),
                outcomes
            )
        }
    }

    @Test fun aStackChangeInsideCancelledStopsTheBackThatCausedIt() {
        val external = Key(detail.copy(id = NavigationEntryId("external")))
        assertCancelledCallbackStopsTheBack { stack[stack.lastIndex] = external }
        compose.runOnIdle {
            assertEquals(listOf(root, external.entry), stack.map { it.entry })
            assertSame(external, stack.last())
        }
    }

    @Test fun retirementInsideCancelledStopsTheBackThatCausedIt() {
        assertCancelledCallbackStopsTheBack { host.retire() }
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertNull(host.visibleEntries.value)
        }
    }

    @Test fun anEntryThatChangesInsideCancelledStopsTheBackThatCausedIt() {
        assertCancelledCallbackStopsTheBack {
            resolveKey = {
                if (it.entry == detail) detail.copy(destination = NavigationDestinationKey("other")) else it.entry
            }
        }
        compose.runOnIdle { assertEquals(listOf(root, detail), stack.map { it.entry }) }
    }

    @Test fun aRequestInsideCancelledIsRejectedAndTheBackGoesOn() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        val own = request(detail.id, NavigationOperation.Pop(root.id), "own-pop")
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Cancelled) host.execute(own)
        }
        executeUntilMidTransition(push)
        pressBack()
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity),
                    NavigationOutcome.Rejected(own.identity)
                ),
                outcomes.take(3)
            )
            assertCommittedPop(outcomes.drop(3), detail, root)
        }
    }

    @Test fun aSecondBackInsideCancelledReplacesTheFirstInsteadOfAddingToIt() {
        mount()
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        settleOverRoot(detail)
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Cancelled) host.onBack()
        }
        val push = request(detail.id, NavigationOperation.Push(editor), "push")
        executeUntilMidTransition(push)
        pressBack()
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(
                listOf(NavigationOutcome.Accepted(push.identity), NavigationOutcome.Cancelled(push.identity)),
                outcomes.take(2)
            )
            assertCommittedPop(outcomes.drop(2), editor, detail)
        }
    }

    @Test fun aBackThatCannotPopLeavesThePendingOperationAlone() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        // Inside the host's own Accepted callback.
        receive = { outcome ->
            outcomes.add(outcome)
            if (outcome is NavigationOutcome.Accepted) host.onBack()
        }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            host.execute(push)
            // An entry that this host does not recognise at the moment.
            resolveKey = { null }
            host.onBack()
            // The new page, and then its parent, with another description than the one this host knows.
            listOf(detail, root).forEach { rebound ->
                resolveKey = {
                    if (it.entry == rebound) rebound.copy(destination = NavigationDestinationKey("other")) else it.entry
                }
                host.onBack()
            }
            resolveKey = { it.entry }
            // A stack that is not the one the push expects.
            val external = Key(detail.copy(id = NavigationEntryId("external")))
            stack.add(external)
            host.onBack()
            assertSame(external, stack.removeAt(stack.lastIndex))
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
            assertEquals(listOf(root, detail), stack.map { it.entry })
        }
        settle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Committed(push.identity, NavigationEntryAddress(identity, detail.id))
                ),
                outcomes
            )
        }
    }

    @Test fun aBackWhileTheAppIsPausedLeavesThePendingOperationAlone() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        executeUntilMidTransition(push)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.runOnUiThread {
            host.onBack()
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
            assertEquals(listOf(root, detail), stack.map { it.entry })
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        settle()
        assertPushCommitted(push)
    }

    @Test fun aBackInsideTheHostsOwnStackChangeLeavesThePendingOperationAlone() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        var calls = 0
        compose.runOnIdle {
            // This observer runs inside the write that adds the new page to the stack.
            val observer = Snapshot.registerGlobalWriteObserver {
                if (calls == 0 && stack.size == 2) {
                    calls++
                    host.onBack()
                }
            }
            try { host.execute(push) } finally { observer.dispose() }
            assertEquals(1, calls)
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
        }
        settle()
        assertPushCommitted(push)
    }

    private fun assertPushCommitted(push: NavigationRequest) = compose.runOnIdle {
        assertEquals(listOf(root, detail), stack.map { it.entry })
        assertEquals(
            listOf(
                NavigationOutcome.Accepted(push.identity),
                NavigationOutcome.Committed(push.identity, NavigationEntryAddress(identity, detail.id))
            ),
            outcomes
        )
    }

    /** Changes the stack during a push and leaves it changed: the host ends the push and keeps the app's stack. */
    private fun assertChangedStackEndsThePush(back: () -> Unit) {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        val external = Key(detail.copy(id = NavigationEntryId("external")))
        executeUntilMidTransition(push)
        compose.runOnUiThread {
            stack[stack.lastIndex] = external
            back()
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(push.identity)), outcomes)
        }
        settle()
        compose.runOnIdle {
            assertEquals(
                listOf<NavigationOutcome>(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity)
                ),
                outcomes
            )
            assertEquals(listOf(root, external.entry), stack.map { it.entry })
        }
    }

    @Test fun aStackThatTheAppChangedEndsThePendingOperationWithoutABack() = assertChangedStackEndsThePush {}

    @Test fun aStackThatTheAppChangedEndsThePendingOperationWithABack() = assertChangedStackEndsThePush { host.onBack() }

    @Test fun aBackFromAnEntryThatDoesNotNameTheEntryBelowLeavesItsReplacementAlone() {
        mount()
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        settleOverRoot(detail, editor)
        // The app removes the page between the two, so the editor names a parent that is not below it.
        compose.runOnIdle { stack.removeAt(1) }
        val replacement = editor.copy(id = NavigationEntryId("replacement"))
        val replace = request(editor.id, NavigationOperation.Replace(replacement), "replace")
        compose.runOnIdle {
            host.execute(replace)
            host.onBack()
            assertEquals(listOf<NavigationOutcome>(NavigationOutcome.Accepted(replace.identity)), outcomes)
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root, replacement), stack.map { it.entry })
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(replace.identity),
                    NavigationOutcome.Committed(replace.identity, NavigationEntryAddress(identity, replacement.id))
                ),
                outcomes
            )
        }
    }

    /** Gives the detail page a Back handler that keeps the page. Returns how often it was asked, and if it is there. */
    private fun guardDetailInsideItsPage(): Pair<() -> Int, () -> Boolean> {
        var asked = 0
        var composed = false
        pageBackHandler = { key ->
            if (key.entry == detail) {
                BackHandler { asked++ }
                DisposableEffect(Unit) {
                    composed = true
                    onDispose { composed = false }
                }
            }
        }
        return Pair({ asked }, { composed })
    }

    @Test fun twoBacksInOneTurnRemoveACoveredPageBeforeTheHandlerInsideItCanAsk() {
        val (asked, composed) = guardDetailInsideItsPage()
        mount()
        settleOverRoot(detail, NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id))
        compose.runOnIdle { assertEquals(false, composed(), "The covered page is not composed") }
        compose.runOnUiThread {
            pressBack()
            pressBack()
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(0, asked())
        }
    }

    @Test fun anExitPolicyInOnBackKeepsACoveredPageAfterTwoBacksInOneTurn() {
        var asked = 0
        backPolicy = {
            if (stack.last().entry == detail) {
                assertNull(host.visibleEntry, "The page that Back would remove is known only from the stack")
                asked++
            } else {
                host.onBack()
            }
        }
        mount()
        val editor = NavigationEntry(NavigationEntryId("editor"), NavigationDestinationKey("editor"), detail.id)
        settleOverRoot(detail, editor)
        compose.runOnUiThread {
            pressBack()
            pressBack()
        }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(1, asked)
            assertCommittedPop(outcomes, editor, detail)
        }
    }

    @Test fun aHandlerInsideThePageOnTopIsAskedWhileThatPageIsStillOpening() {
        val (asked, _) = guardDetailInsideItsPage()
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        executeUntilMidTransition(push)
        pressBack()
        settle()
        assertPushCommitted(push)
        assertEquals(1, asked())
    }

    /** Starts a predictive Back 200 ms into a push of the detail page, and holds it. */
    private fun beginGestureDuringPush(): NavigationRequest {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push")
        executeUntilMidTransition(push)
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 100f, .35f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()
        // Without a gesture, the push has settled by now and only the detail page is left on the screen.
        compose.mainClock.advanceTimeBy(1000)
        compose.onAllNodes(hasText("Retained Tasks") or hasText("Exact task detail")).assertCountEquals(2)
        return push
    }

    @Test fun aCompletedBackGestureDuringAPushReturnsToTheRoot() {
        val push = beginGestureDuringPush()
        pressBack()
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(NavigationOutcome.Accepted(push.identity), outcomes.first())
            // NavDisplay decides whether the page settles during the gesture.
            val pushEnds = listOf(
                NavigationOutcome.Cancelled(push.identity),
                NavigationOutcome.Committed(push.identity, NavigationEntryAddress(identity, detail.id))
            )
            assertTrue(outcomes[1] in pushEnds, "${outcomes[1]}")
            assertCommittedPop(outcomes.drop(2), detail, root)
        }
        compose.onNodeWithText("Retained Tasks").assertIsDisplayed()
    }

    @Test fun aCancelledBackGestureDuringAPushKeepsTheNewPage() {
        val push = beginGestureDuringPush()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        settle()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Committed(push.identity, NavigationEntryAddress(identity, detail.id))
                ),
                outcomes
            )
        }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
    }

    @Test fun pushCancelsWithoutMutatingStackOrConsumingEntryIdWhenTargetStopsResolvingInAccepted() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push-target-dropped-in-accepted")
        receive = { outcome ->
            outcomes += outcome
            if (outcome is NavigationOutcome.Accepted) {
                resolveKey = { key -> if (key.entry.id == detail.id) null else key.entry }
            }
        }
        compose.runOnIdle { host.execute(push) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity),
                ),
                outcomes,
            )
            assertEquals(listOf(root), stack.map { it.entry })
            assertEquals(NavigationEntryAddress(identity, root.id), host.visibleEntry)
            assertEquals(NavigationEntryAddress(identity, root.id), host.visibleEntries.value)
        }
        // The cancelled entry ID was not consumed and can be used again once resolve returns it.
        resolveKey = { it.entry }
        receive = outcomes::add
        outcomes.clear()
        val retry = request(root.id, NavigationOperation.Push(detail), "push-reuse-cancelled-id")
        compose.runOnIdle { host.execute(retry) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(retry.identity),
                    NavigationOutcome.Committed(retry.identity, NavigationEntryAddress(identity, detail.id)),
                ),
                outcomes,
            )
        }
    }

    @Test fun replaceCancelsWithoutMutatingStackOrConsumingEntryIdWhenTargetChangesInAccepted() {
        mount()
        val firstPush = request(root.id, NavigationOperation.Push(detail), "push-before-replace")
        compose.runOnIdle { host.execute(firstPush) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        outcomes.clear()

        val replacement = NavigationEntry(NavigationEntryId("task-b"), NavigationDestinationKey("detail-b"), root.id)
        val replace = request(detail.id, NavigationOperation.Replace(replacement), "replace-target-changed-in-accepted")
        receive = { outcome ->
            outcomes += outcome
            if (outcome is NavigationOutcome.Accepted) {
                resolveKey = { key ->
                    if (key.entry.id == replacement.id) replacement.copy(destination = NavigationDestinationKey("changed"))
                    else key.entry
                }
            }
        }
        compose.runOnIdle { host.execute(replace) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(replace.identity),
                    NavigationOutcome.Cancelled(replace.identity),
                ),
                outcomes,
            )
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntry)
            assertEquals(NavigationEntryAddress(identity, detail.id), host.visibleEntries.value)
        }
        // The cancelled entry ID was not consumed and can be used again.
        resolveKey = { it.entry }
        receive = outcomes::add
        outcomes.clear()
        val retry = request(detail.id, NavigationOperation.Replace(replacement), "replace-reuse-cancelled-id")
        compose.runOnIdle { host.execute(retry) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(listOf(root, replacement), stack.map { it.entry })
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(retry.identity),
                    NavigationOutcome.Committed(retry.identity, NavigationEntryAddress(identity, replacement.id)),
                ),
                outcomes,
            )
        }
    }

    @Test fun pushCancelsWithoutStackMutationWhenPostAcceptedTargetResolveRetiresHost() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push-resolve-retires-after-accepted")
        var retireNextResolve = false
        receive = { outcome ->
            outcomes += outcome
            if (outcome is NavigationOutcome.Accepted) {
                retireNextResolve = true
                resolveKey = { key ->
                    if (retireNextResolve && key.entry.id == detail.id) {
                        retireNextResolve = false
                        host.retire()
                    }
                    key.entry
                }
            }
        }
        compose.runOnIdle { host.execute(push) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity),
                ),
                outcomes,
            )
            assertEquals(listOf(root), stack.map { it.entry })
        }
    }

    @Test fun pushCancelsWithoutFurtherStackMutationWhenPostAcceptedTargetResolveMutatesStack() {
        mount()
        val push = request(root.id, NavigationOperation.Push(detail), "push-resolve-mutates-stack-after-accepted")
        val external = NavigationEntry(NavigationEntryId("external"), NavigationDestinationKey("external"), root.id)
        var mutateNextResolve = false
        receive = { outcome ->
            outcomes += outcome
            if (outcome is NavigationOutcome.Accepted) {
                mutateNextResolve = true
                resolveKey = { key ->
                    if (mutateNextResolve && key.entry.id == detail.id) {
                        mutateNextResolve = false
                        stack.add(Key(external))
                    }
                    key.entry
                }
            }
        }
        compose.runOnIdle { host.execute(push) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    NavigationOutcome.Accepted(push.identity),
                    NavigationOutcome.Cancelled(push.identity),
                ),
                outcomes,
            )
            assertEquals(listOf(root, external), stack.map { it.entry })
        }
    }

    @Test fun pushCancelsWithoutMutatingStackWhenPostAcceptedTargetResolveTemporarilyMutatesStack() {
        mount()
        val temporary = NavigationEntry(NavigationEntryId("temp"), NavigationDestinationKey("temp"), root.id)
        for (inMutableSnapshot in listOf(false, true)) {
            outcomes.clear()
            val push = request(
                root.id,
                NavigationOperation.Push(detail),
                "push-resolve-temp-mutates-stack-$inMutableSnapshot",
            )
            var mutateNextResolve = false
            var capturedSnapshot: Snapshot? = null
            receive = { outcome ->
                outcomes += outcome
                if (outcome is NavigationOutcome.Accepted) {
                    capturedSnapshot = Snapshot.current
                    mutateNextResolve = true
                    resolveKey = { key ->
                        if (mutateNextResolve && key.entry.id == detail.id) {
                            mutateNextResolve = false
                            // Detected whether re-entering the global snapshot or an enclosing MutableSnapshot.
                            checkNotNull(capturedSnapshot).enter {
                                stack.add(Key(temporary))
                                stack.removeAt(stack.lastIndex)
                            }
                        }
                        key.entry
                    }
                }
            }
            compose.runOnIdle {
                if (inMutableSnapshot) Snapshot.withMutableSnapshot { host.execute(push) }
                else host.execute(push)
            }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(
                    listOf(
                        NavigationOutcome.Accepted(push.identity),
                        NavigationOutcome.Cancelled(push.identity),
                    ),
                    outcomes,
                )
                assertEquals(listOf(root), stack.map { it.entry })
            }
            resolveKey = { it.entry }
        }
        // Entry ID was not consumed.
        receive = outcomes::add
        outcomes.clear()
        val retry = request(root.id, NavigationOperation.Push(detail), "push-after-temp-mutation")
        compose.runOnIdle { host.execute(retry) }
        compose.onNodeWithText("Exact task detail").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(root, detail), stack.map { it.entry })
            assertIs<NavigationOutcome.Committed>(outcomes.last())
        }
    }
}
