import CobraNavigation
import ReferenceShared
import SwiftUI
import UIKit

/// Every call builds new screens and a new native stack from the same state.
@MainActor
func makeReferenceRootController(state: ReferenceState) -> UIViewController {
    UIHostingController(rootView: ReferenceRootView(state: state))
}

private struct ReferenceRootView: View {
    let state: ReferenceState
    @StateObject private var current: CurrentSession

    init(state: ReferenceState) {
        self.state = state
        _current = StateObject(wrappedValue: CurrentSession(state: state))
    }

    var body: some View {
        if let session = current.session {
            // A new session gets new tabs and a new native stack, so nothing of the last one is left.
            SignedInTabs(state: state, session: session).id(session.id)
        } else {
            CobraControllerHost(factory: { ReferenceControllersKt.createSignInController(state: state) })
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

private struct SignedInTabs: View {
    let state: ReferenceState
    let session: Session
    @StateObject private var navigator: TaskNavigator
    @State private var selection: ReferenceTab

    init(state: ReferenceState, session: Session) {
        self.state = state
        self.session = session
        _navigator = StateObject(wrappedValue: TaskNavigator(state: state, session: session))
        _selection = State(initialValue: session.selectedTab)
    }

    var body: some View {
        CobraTabHost(selection: $selection, tabs: [
            CobraTabDescriptor(id: ReferenceTab.tasks, title: "Tasks", systemImage: "checklist"),
            CobraTabDescriptor(id: ReferenceTab.account, title: "Account", systemImage: "person.crop.circle")
        ]) { tab in
            CobraTabContent(
                CobraControllerHost(
                    factory: { [navigator] in
                        tab == .tasks
                            ? navigator.navigationController
                            : ReferenceControllersKt.createAccountController(state: state, session: session)
                    },
                    onDismantle: { [navigator] _ in if tab == .tasks { navigator.retire() } }
                ),
                // The form covers the tabs, so a running save cannot be left by switching tab.
                barVisible: !navigator.isEditing
            )
            // The shared forms make their own room for the keyboard.
            .ignoresSafeArea(.keyboard)
        }
        .onChange(of: selection) { tab in
            // A tap on a tab can land while a form is opening. The form then stays in front.
            if !navigator.isEditing { session.selectedTab = tab }
            if session.selectedTab != tab { selection = session.selectedTab }
        }
    }
}
