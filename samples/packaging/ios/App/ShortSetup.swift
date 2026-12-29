import CobraNavigation
import PackagingSample
import SwiftUI

extension CobraToolbarAction: @retroactive CobraStackToolbarAction {}
extension CobraToolbar: @retroactive CobraStackToolbar {}

@main
struct MyApp: App {
    private let app = IosApp()
    private let usesToolbar = ProcessInfo.processInfo.arguments.contains("--toolbar")

    var body: some Scene {
        WindowGroup {
            CobraTabStacks(tabs: [
                CobraTabDescriptor(id: "recipes", title: "Recipes", systemImage: "book"),
                CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape"),
            ]) { destination, stack in
                if usesToolbar {
                    let page = app.toolbarPage(destination: destination, open: stack.open, close: stack.close)
                    return CobraStackPage(
                        toolbar: page.toolbar, controller: page.controller,
                        mayClose: page.mayClose, askToClose: page.askToClose
                    )
                }
                let page = app.page(destination: destination, open: stack.open, close: stack.close)
                return CobraStackPage(
                    title: page.title, controller: page.controller,
                    mayClose: page.mayClose, askToClose: page.askToClose
                )
            }
        }
    }
}
