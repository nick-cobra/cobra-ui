# Verify and release Cobra UI

Use Gradle 9.7.0, Java 21, the Android API 37.1 SDK and Xcode 26 or later on an Apple Silicon Mac. Run the metadata and release-recovery tests first.

```sh
python3 -m unittest verify_packaging_test release_ref_test
python3 verify_packaging.py --check-contracts --output /tmp/cobra-ui-packaging
```

Use a new output directory. The verifier builds from a copied source tree with Gradle's build cache off, so outputs cached from another checkout are never reused. It publishes the Kotlin root and target modules into an isolated Maven repository, runs both Android library suites and the sample Android suite, assembles the APK and links an iOS device and simulator XCFramework. It checks the committed compiler-generated ABI snapshots and checksums in the Gradle metadata. On Linux, add `--android-only` for the Android-only subset.

On a Mac with Apple silicon, Xcode with an iOS simulator, and Gradle 9.7.0, run the iOS simulator suites of both Kotlin modules and the Swift package:

```sh
python3 run_ios_tests.py
```

CI runs the same command in `verify (macos-latest)`. It prints how many tests ran in each suite, and fails when a test fails or a suite runs none.

Build the iOS sample using the [sample instructions](../samples/packaging/README.md). When checking a new release in a clean iOS consumer, add the library by Git URL at the exact proposed version and build against an XCFramework linked from the publicly available Kotlin coordinates. Running the sample's own test suites on a simulator is optional.

### Compare behaviour with the released version

Before a review that changes a component's state or presentation code, compare it with the release that consumers use, not only with the new intent:

1. Read the diff of each changed component from that release's tag. List every behaviour the change removes or replaces, on each platform.
2. For each one, name a test that fails if it is lost, or say in the changelog that the change is intended. Add a missing test on both platforms, under the same name.
3. Run those tests against that release's source as well. A test that passes there and fails on the new version is a regression. A test that fails there marks a change to explain.

Put the list and both runs in the pull request.

## Publish the initial release

1. Review a clean source commit. Record the full SHA and the isolated build's artifact hashes before public publication. The source root contains the Swift package manifest.
2. Commit only the Maven repository bytes to an independent Git tree and record its full SHA. Keep the Kotlin root artifacts and matching Android, iOS device and iOS simulator artifacts for both modules together. Keep that commit reachable under `maven-v0.1.0`.
3. For the initial source and the two tags, use `python3 release_ref.py <remote> <full-ref> <expected-commit>`. The command reads the remote before creating each ref and checks it again after the push. It skips a matching ref and refuses a conflicting ref. The version tags are `refs/tags/maven-v0.1.0` and `refs/tags/v0.1.0`.
4. Verify all public Maven bytes anonymously through the HTTPS URL pinned to the artifact commit. Install the pinned Kotlin dependencies and the Swift source tag from clean consumers and record the successful builds.
5. Publish the GitHub release for the existing source tag with a manifest that gives the source and Maven commits, both tags, coordinates, artifact digests and consumer results. On retry, fetch the existing release and manifest. Resume a missing upload when the tag still matches. Accept an existing manifest only when its bytes match the reviewed local copy. Use a new version for different source or artifacts.
