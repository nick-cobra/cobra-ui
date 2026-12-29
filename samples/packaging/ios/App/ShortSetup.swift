import CobraNavigation
import PackagingSample
import SwiftUI

@main
struct MyApp: App {
    private let app = IosApp()

    var body: some Scene {
        WindowGroup {
            CobraTabStacks(tabs: [
                CobraTabDescriptor(id: "recipes", title: "Recipes", systemImage: "book"),
                CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape"),
            ]) { destination, stack in
                let page = app.page(destination: destination, open: stack.open, close: stack.close)
                return CobraStackPage(
                    title: page.title, controller: page.controller,
                    mayClose: page.mayClose, askToClose: page.askToClose
                )
            }
        }
    }
}
