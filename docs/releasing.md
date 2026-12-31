# Verify and release Cobra UI

Use Java 21, the Android API 37.1 SDK and Xcode 26 or later on an Apple Silicon Mac. The scripts use this repository's own Gradle, `gradlew`. Run the metadata and release-recovery tests first.

```sh
python3 -m unittest verify_packaging_test release_ref_test central_files_test central_release_test check_install_test
python3 verify_packaging.py --check-contracts --output /tmp/cobra-ui-packaging
```

Use a new output directory. The verifier builds from a copied source tree with Gradle's build cache off, so outputs cached from another checkout are never reused. It publishes the Kotlin root and target modules into an isolated Maven repository, runs both Android library suites and the Android suites of the packaging sample and the reference app, assembles both APKs and links an iOS device and simulator XCFramework for each. It checks that each took both libraries from that repository and not from the source beside it, and that the packaging sample's build stops when one of them is missing there. It checks the committed compiler-generated ABI snapshots and checksums in the Gradle metadata, and that every module has the licence, developer and source links, the sources, the documentation and the checksums that Maven Central requires. On Linux, add `--android-only` for the Android-only subset.

On a Mac with Apple silicon and Xcode with an iOS simulator, run the iOS simulator suites of both Kotlin modules and the Swift package:

```sh
python3 run_ios_tests.py
```

CI runs the same command in `verify-ios-tests (macos-latest)`. It shares the tests between two new simulators; `--simulators 1` runs them one after another. It prints how many tests ran in each suite, and fails when a test fails or a suite runs none.

Build the iOS sample using the [sample instructions](../samples/packaging/README.md). When checking a new release in a clean iOS consumer, add the library by Git URL at the exact proposed version and build against an XCFramework linked from the publicly available Kotlin coordinates. Running the sample's own test suites on a simulator is optional.

### Compare behaviour with the released version

Before a review that changes a component's state or presentation code, compare it with the release that consumers use, not only with the new intent:

1. Read the diff of each changed component from that release's tag. List every behaviour the change removes or replaces, on each platform.
2. For each one, name a test that fails if it is lost, or say in the changelog that the change is intended. Add a missing test on both platforms, under the same name.
3. Run those tests against that release's source as well. A test that passes there and fails on the new version is a regression. A test that fails there marks a change to explain.

Put the list and both runs in the pull request.

## Mark what the current release does not have

The README and the [component guide](components-and-navigation.md) on `main` describe features before they are released.
A mark such as **From 0.3.0** says which version brings a feature.

1. **The pull request that adds a public feature adds the mark,** in the README's table and in the component guide, with
   the next planned version. A new parameter of an existing component gets one too.
2. **The release pull request adds install steps for the new version,** marked in the same way. It keeps the current
   release's install steps and every mark, because the new version is not available yet. If the planned version has
   changed, it updates the marks.
3. **After the release is published and its public files are verified, a small follow-up pull request** removes the marks
   for that version and the old install steps.

Between steps 2 and 3, a reader sees the mark beside the feature and beside the new install steps, and can still install
the current release.

To find a missing mark, compare the public API with the current release `X.Y.Z`. Every addition that the two documents
describe needs one:

```sh
git diff vX.Y.Z -- '*/api/*' swift/Sources
```

## Publish the initial release

1. Review a clean source commit. Record the full SHA and the isolated build's artifact hashes before public publication. The source root contains the Swift package manifest.
2. Commit only the Maven repository bytes to an independent Git tree and record its full SHA. Keep the Kotlin root artifacts and matching Android, iOS device and iOS simulator artifacts for both modules together. Keep that commit reachable under `maven-v0.1.0`.
3. For the initial source and the two tags, use `python3 release_ref.py <remote> <full-ref> <expected-commit>`. The command reads the remote before creating each ref and checks it again after the push. It skips a matching ref and refuses a conflicting ref. The version tags are `refs/tags/maven-v0.1.0` and `refs/tags/v0.1.0`.
4. Verify all public Maven bytes anonymously through the HTTPS URL pinned to the artifact commit. Install the pinned Kotlin dependencies and the Swift source tag from clean consumers and record the successful builds.
5. Publish the GitHub release for the existing source tag with a manifest that gives the source and Maven commits, both tags, coordinates, artifact digests and consumer results. On retry, fetch the existing release and manifest. Resume a missing upload when the tag still matches. Accept an existing manifest only when its bytes match the reviewed local copy. Use a new version for different source or artifacts.

## Publish to Maven Central

0.3.0 is the first version on Maven Central. The maintainer publishes with `central_release.py` from their own Mac. CI never publishes and has no publishing secret.

### Once per maintainer

1. Sign in to the [Central Portal](https://central.sonatype.com) with the `nick-cobra` GitHub account, which gives the `io.github.nick-cobra` namespace.
2. Create a publishing token there. Write its username and password on two lines in `~/.cobra-ui/central-token` and run `chmod 600` on the file.
3. Install GnuPG, create a signing key and send its public part to `keyserver.ubuntu.com` or `keys.openpgp.org`. The key stays in GnuPG's own keyring. The command signs with the primary key, because Central cannot verify a signing subkey.

Never commit, print or paste the token or the private key.

### Before publication

CI does not run after a merge. When `main` is at the release commit, start it by hand:

```sh
gh workflow run ci.yml --repo nick-cobra/cobra-ui --ref main
```

Both jobs, `verify (macos-latest)` and `verify-ios-tests (macos-latest)`, must pass on the release commit. Do not publish the version until they have.

Rehearse with the version that will be published. This builds it, signs a bundle with a throwaway key, checks it, and installs from it in a new project:

```sh
python3 verify_packaging.py --check-contracts --version X.Y.Z --output /tmp/cobra-ui-rehearsal
python3 central_files.py --repository /tmp/cobra-ui-rehearsal/maven --version X.Y.Z --output /tmp/cobra-ui-bundle
python3 check_install.py --output /tmp/cobra-ui-install new-app --version X.Y.Z --bundle /tmp/cobra-ui-bundle/bundle.zip
python3 check_install.py --output /tmp/cobra-ui-old old-releases
```

### Publish a version

Publishing is final: a version on Central can never be changed or removed. Each version needs the owner's explicit yes. Use a clean checkout of the release commit on `main`.

1. `python3 central_release.py --version X.Y.Z prepare --key FINGERPRINT` builds that commit, signs the files, checks them and records the bundle in `~/.cobra-ui/central`: its SHA-256, the commit and the hash of each file. It uploads nothing.
2. `… upload` sends the recorded bundle to Central once and waits until Central has checked it. Nothing becomes public. If you stop the command while it waits, run it again: it only asks.
3. `… publish` publishes the bundle after you type the version.
4. `… finish` compares every public file with the recorded hashes. New files can take a while to appear, so run it again while it lists files as not public or not readable. If files are still missing after an hour, look at the state in the Central Portal: Central can accept the request and not start. If a file differs, stop: that version cannot be repaired, and the next one needs a new number.

The command sends an upload and a publish request only once. It saves that it is about to send one before it does. So when something goes wrong, **first run the same command again**: it reads the record and says what to do. You do the rest in the [Central Portal](https://central.sonatype.com/publishing/deployments), where a deployment has the bundle's name that the command shows.

While the command does not say that publication was requested, first look at the state in the Central Portal. `PUBLISHING` or `PUBLISHED` means that it was published there: run `finish` until every file is public, and use a new version if files are still missing after a day. In every other state:

| What happened | What to do |
| --- | --- |
| The upload was interrupted, and the command has no deployment ID | Drop the deployment if it is there. Then `prepare` again |
| Central refused the bundle (`FAILED`) | The command shows the errors. Drop the deployment, then `prepare` a corrected bundle |
| A checked bundle should not be published, or the signing key changed | Drop the deployment, then `prepare` again |
| Central keeps giving an answer that the command cannot use, or still has a deployment that you dropped | Drop the deployment if it is there, and use a new version |

After an upload was started, `prepare` asks you to confirm that the Central Portal shows no deployment of this version. If one is `PUBLISHING` or `PUBLISHED`, do not drop it: stop `prepare` and run `finish`. Otherwise drop every one of them first.

Once the command says that publication was requested, `prepare` always refuses this version. The state in the Central Portal decides:

| State | What to do |
| --- | --- |
| `VALIDATED` | Publish it there, then `finish`. Or drop it and use a new version |
| `FAILED` | Drop it and use a new version |
| `PUBLISHING` or `PUBLISHED` | Run `finish` until every file is public. If files are still missing after a day, use a new version |
| Not there | Run `finish` until every file is public. If files are still missing after a day, use a new version |

If `finish` finds a public file that differs, do not repair this version. Use a new one.

The record in `~/.cobra-ui/central/X.Y.Z` is the only one, so run every command for a version on the same Mac and account. A new token changes nothing else: replace the file and continue. If your account has no rights to the namespace, Central refuses the upload, and the command stops.

### After publication (required)

1. Install from Central in a new project with an empty Gradle cache: `python3 check_install.py --output /tmp/cobra-ui-central new-app --version X.Y.Z`
2. Check that the older versions still install: `python3 check_install.py --output /tmp/cobra-ui-old-after old-releases`. The commits, `maven-v*` tags and GitHub releases of 0.2.0, 0.2.1 and 0.2.2 must stay as they are.
3. Record the results of `finish` and of both checks in the version's release manifest.
4. Open the follow-up pull request of step 3 in [Mark what the current release does not have](#mark-what-the-current-release-does-not-have). In the README and the component guide, also change the version that they name as the current release, and the tag in the component guide's link to that release's own guide.
5. After every release, change the tag under "Build against a public release" in the [sample's README](../samples/packaging/README.md). From 0.3.0 the sample at that tag has the Gradle wrapper, and Maven Central has its packages, so shorten that section for 0.3.0.
