// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "PackagingUmbrella",
    platforms: [.iOS(.v16)],
    products: [.library(name: "PackagingSample", targets: ["PackagingSample"])],
    targets: [.binaryTarget(name: "PackagingSample", path: "Artifacts/PackagingSample.xcframework")]
)
