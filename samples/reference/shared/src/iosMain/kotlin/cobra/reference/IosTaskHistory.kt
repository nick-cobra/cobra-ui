package cobra.reference

import cobra.navigation.NavigationEntryId

/**
 * What the Swift navigation host needs from the session's history. UIKit owns the visible stack, so
 * the history changes only when the host reports the entry that actually became visible.
 */
fun Session.routes(): List<TaskRoute> = history.toList()

fun Session.createRoute(destination: String, taskId: String, parentId: String): TaskRoute =
    route(newEntry(destination, taskId, NavigationEntryId(parentId)))

/** Record a settled transition: [opened] was pushed, or the steps above [visibleId] were closed. */
fun Session.settle(visibleId: String, opened: TaskRoute?) {
    if (opened?.id == visibleId) {
        if (history.last().id != visibleId) history.add(opened)
    } else if (history.any { it.id == visibleId }) {
        while (history.last().id != visibleId) history.removeAt(history.lastIndex)
    }
}
