// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "ReferenceUmbrella",
    platforms: [.iOS(.v16)],
    products: [.library(name: "ReferenceShared", targets: ["ReferenceShared"])],
    targets: [.binaryTarget(name: "ReferenceShared", path: "Artifacts/ReferenceShared.xcframework")]
)
