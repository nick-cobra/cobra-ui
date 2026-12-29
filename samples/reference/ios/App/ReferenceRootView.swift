import CobraNavigation
import ReferenceShared
import SwiftUI

/// The sign-in screen, or the tabs of the signed-in account. The screens are in Kotlin.
struct ReferenceRootView: View {
    let state: ReferenceState
    @StateObject private var current: CurrentSession

    init(state: ReferenceState) {
        self.state = state
        _current = StateObject(wrappedValue: CurrentSession(state: state))
    }

    var body: some View {
        if let session = current.session {
            let pages = ReferencePages(state: state, session: session)
            CobraTabStacks(tabs: [
                CobraTabDescriptor(id: "tasks", title: "Tasks", systemImage: "checklist"),
                CobraTabDescriptor(id: "account", title: "Account", systemImage: "person.crop.circle"),
            ]) { destination, stack in
                let page = pages.page(destination: destination, open: stack.open, close: stack.close)
                return CobraStackPage(
                    title: page.title, controller: page.controller,
                    mayClose: page.mayClose, askToClose: page.askToClose
                )
            }
            // A new session gets new tabs and pages, so nothing of the last one is left.
            .id(session.id)
        } else {
            CobraControllerHost(factory: { ReferencePagesKt.createSignInController(state: state) })
                .ignoresSafeArea()
        }
    }
}

private final class CurrentSession: ObservableObject {
    @Published private(set) var session: Session?
    private var stop: (() -> Void)?

    init(state: ReferenceState) {
        let stop = state.watchSession { [weak self] in self?.session = $0 }
        self.stop = { _ = stop() }
    }

    deinit { stop?() }
}
