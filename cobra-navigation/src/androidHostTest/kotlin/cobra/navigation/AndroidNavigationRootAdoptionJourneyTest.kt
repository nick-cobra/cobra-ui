package cobra.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation3.runtime.NavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class AndroidNavigationRootAdoptionJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun anApprovedRestoredChainUsesFreshOwnershipAndKeepsThePhysicalEntries() {
        val fixture = AndroidNav3RootAdoptionFixture(compose)
        fixture.mount()
        val tab = fixture.tabs.single()
        val exactRoot = tab.stack.single()
        val rootOwner = tab.owners.getValue(tab.root.id)
        fixture.push(tab, tab.detail)
        compose.onNodeWithText("Draft title").performTextReplacement("Retained original detail")
        val exactDetail = tab.stack.last()
        val detailOwner = tab.owners.getValue(tab.detail.id)
        fixture.push(tab, tab.child)
        val exactChild = tab.stack.last()
        val childOwner = tab.owners.getValue(tab.child.id)
        val original = tab.host
        val oldIdentity = tab.identity
        val chain = listOf(exactRoot, exactDetail, exactChild)
        compose.runOnIdle {
            val malformed = listOf(
                emptyList(),
                chain.reversed(),
                chain.drop(1),
                listOf(exactRoot, exactChild),
                listOf(exactRoot, AdoptionKey(tab.detail.copy(id = tab.root.id)))
            )
            malformed.forEach { keys ->
                assertFailsWith<IllegalArgumentException> {
                    AndroidNav3NavigationHost(
                        oldIdentity.copy(mountId = NavigationMountId("invalid")),
                        NavBackStack(*keys.toTypedArray()),
                        tab.lifecycle,
                        tab.scope,
                        {},
                        { it.entry },
                        ::AdoptionKey
                    )
                }
                assertSame(exactChild, tab.stack.last())
                assertEquals(NavigationEntryAddress(oldIdentity, tab.child.id), original.visibleEntry)
            }
            tab.identity = oldIdentity.copy(mountId = NavigationMountId("fresh-successor"))
        }
        compose.onNodeWithText("Detail child 0").assertIsDisplayed()
        compose.runOnIdle {
            chain.forEachIndexed { index, exact -> assertSame(exact, tab.stack[index]) }
            assertNull(original.visibleEntry)
            assertEquals(NavigationEntryAddress(tab.identity, tab.child.id), tab.host.visibleEntry)
            val stale = tab.request(tab.child.id, NavigationOperation.Pop(tab.detail.id), oldIdentity)
            original.execute(stale)
            assertIs<NavigationOutcome.Rejected>(tab.outcomes.last())
            original.retire()
            tab.host.execute(stale)
            assertIs<NavigationOutcome.Rejected>(tab.outcomes.last())
            assertSame(exactChild, tab.stack.last())
            assertOwner(childOwner, tab.owners.getValue(tab.child.id))
        }
        fixture.pop(tab, tab.detail.id)
        compose.onNodeWithText("Original detail 0").assertIsDisplayed()
        compose.onNodeWithText("Retained original detail").assertIsDisplayed()
        compose.runOnIdle {
            assertSame(exactDetail, tab.stack.last())
            assertOwner(detailOwner, tab.owners.getValue(tab.detail.id))
        }
        fixture.pop(tab, tab.root.id)
        compose.onNodeWithText("Root 0 count 0").assertIsDisplayed()
        val retiringIdentity = tab.identity
        compose.runOnIdle {
            assertSame(exactRoot, tab.stack.single())
            assertOwner(rootOwner, tab.owners.getValue(tab.root.id))
            assertEquals(4, tab.outcomes.count { it is NavigationOutcome.Committed })
            tab.host.retire()
            tab.identity = retiringIdentity.copy(mountId = NavigationMountId("fresh-after-retire"))
        }
        compose.onNodeWithText("Root 0 count 0").assertIsDisplayed()
        compose.runOnIdle {
            tab.host.execute(tab.request(tab.root.id, NavigationOperation.Push(tab.detail), retiringIdentity))
            assertIs<NavigationOutcome.Rejected>(tab.outcomes.last())
            assertSame(exactRoot, tab.stack.single())
            assertOwner(rootOwner, tab.owners.getValue(tab.root.id))
            assertEquals(NavigationEntryAddress(tab.identity, tab.root.id), tab.host.visibleEntry)
        }
    }

    @Test fun visibleRootsInFiveSavedTabsReturnToTheSameEntryAndRetainedState() {
        val fixture = AndroidNav3RootAdoptionFixture(compose, count = 5)
        fixture.mount()
        val stacks = fixture.tabs.map { it.stack }
        val roots = fixture.tabs.map { it.stack.single() }
        val owners = mutableMapOf<Int, AdoptionOwner>()
        fixture.tabs.forEach { tab ->
            fixture.select(tab.index)
            compose.onNodeWithText("Root ${tab.index} count 0").assertIsDisplayed()
            compose.onNodeWithText("Increment root").performClick()
            owners[tab.index] = tab.owners.getValue(tab.root.id)
            assertEquals(NavigationEntryAddress(tab.identity, tab.root.id), tab.host.visibleEntry)
            fixture.push(tab, tab.detail)
            val exactDetail = tab.stack.last()
            val detailOwner = tab.owners.getValue(tab.detail.id)
            val draft = "Retained tab ${tab.index} detail"
            compose.onNodeWithText("Draft title").performTextReplacement(draft)
            fixture.push(tab, tab.child)
            val exactChild = tab.stack.last()
            val childOwner = tab.owners.getValue(tab.child.id)
            fixture.select((tab.index + 1) % 5)
            compose.runOnIdle {
                assertSame(stacks[tab.index], tab.stack)
                assertSame(exactChild, tab.stack.last())
                assertFalse(childOwner.model.cleared)
                assertFalse(detailOwner.model.cleared)
                assertNull(tab.host.visibleEntry)
            }
            fixture.select(tab.index)
            compose.onNodeWithText("Detail child ${tab.index}").assertIsDisplayed()
            compose.runOnIdle { assertOwner(childOwner, tab.owners.getValue(tab.child.id)) }
            fixture.pop(tab, tab.detail.id)
            compose.onNodeWithText(draft).assertIsDisplayed()
            compose.runOnIdle {
                assertSame(exactDetail, tab.stack.last())
                assertOwner(detailOwner, tab.owners.getValue(tab.detail.id))
            }
            fixture.pop(tab, tab.root.id)
            compose.onNodeWithText("Root ${tab.index} count 1").assertIsDisplayed()
            compose.runOnIdle {
                assertSame(roots[tab.index], tab.stack.single())
                assertOwner(owners.getValue(tab.index), tab.owners.getValue(tab.root.id))
                assertEquals(4, tab.outcomes.count { it is NavigationOutcome.Committed })
                val replacement =
                    NavigationEntry(NavigationEntryId("replacement"), NavigationDestinationKey("detail"), null)
                tab.host.execute(tab.request(tab.root.id, NavigationOperation.Replace(replacement)))
                assertIs<NavigationOutcome.Rejected>(tab.outcomes.last())
                assertSame(roots[tab.index], tab.stack.single())
            }
        }
        fixture.tabs.forEach { tab ->
            fixture.select(tab.index)
            compose.onNodeWithText("Root ${tab.index} count 1").assertIsDisplayed()
            compose.runOnIdle {
                assertSame(stacks[tab.index], tab.stack)
                assertSame(roots[tab.index], tab.stack.single())
                assertOwner(owners.getValue(tab.index), tab.owners.getValue(tab.root.id))
            }
        }
    }

    private fun assertOwner(expected: AdoptionOwner, actual: AdoptionOwner) {
        assertSame(expected.key, actual.key)
        assertSame(expected.store.viewModelStore, actual.store.viewModelStore, "The actual entry store must survive")
        assertSame(expected.model, actual.model, "The actual entry model must survive")
        assertFalse(actual.model.cleared)
    }
}
