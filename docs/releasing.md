# Verify and release Cobra UI

Use Gradle 9.7.0, Java 21, the Android API 37.1 SDK and Xcode 26 or later on an Apple Silicon Mac. Run the metadata and release-recovery tests first.

```sh
python3 -m unittest verify_packaging_test release_ref_test central_files_test central_release_test check_install_test
python3 verify_packaging.py --check-contracts --output /tmp/cobra-ui-packaging
```

Use a new output directory. The verifier builds from a copied source tree with Gradle's build cache off, so outputs cached from another checkout are never reused. It publishes the Kotlin root and target modules into an isolated Maven repository, runs both Android library suites and the sample Android suite, assembles the APK and links an iOS device and simulator XCFramework. It checks the committed compiler-generated ABI snapshots and checksums in the Gradle metadata, and that every module has the licence, developer and source links, the sources, the documentation and the checksums that Maven Central requires. On Linux, add `--android-only` for the Android-only subset.

Build the iOS sample using the [sample instructions](../samples/packaging/README.md). When checking a new release in a clean iOS consumer, add the library by Git URL at the exact proposed version and build against an XCFramework linked from the publicly available Kotlin coordinates. Use a suitable iOS simulator for the optional simulator suites.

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

## Publish to Maven Central

0.3.0 is the first version on Maven Central. The maintainer publishes with `central_release.py` from their own Mac. CI never publishes and has no publishing secret.

### Once per maintainer

1. Sign in to the [Central Portal](https://central.sonatype.com) with the `nick-cobra` GitHub account, which gives the `io.github.nick-cobra` namespace.
2. Create a publishing token there. Write its username and password on two lines in `~/.cobra-ui/central-token` and run `chmod 600` on the file.
3. Install GnuPG, create a signing key and send its public part to `keyserver.ubuntu.com` or `keys.openpgp.org`. The key stays in GnuPG's own keyring. The command signs with the primary key, because Central cannot verify a signing subkey.

Never commit, print or paste the token or the private key.

### Before publication

Rehearse with the version that will be published. This builds it, signs a bundle with a throwaway key, checks it, and installs from it in a new project:

```sh
python3 verify_packaging.py --check-contracts --version X.Y.Z --output /tmp/cobra-ui-rehearsal
python3 central_files.py --repository /tmp/cobra-ui-rehearsal/maven --version X.Y.Z --output /tmp/cobra-ui-bundle
python3 check_install.py --output /tmp/cobra-ui-install new-app --version X.Y.Z --bundle /tmp/cobra-ui-bundle/bundle.zip
python3 check_install.py --output /tmp/cobra-ui-old old-releases
```

### Publish a version

Publishing is final: a version on Central can never be changed or removed. Each version needs the owner's explicit yes. Use a clean checkout of the release commit on `main`.

1. `python3 central_release.py --version X.Y.Z prepare --key FINGERPRINT` builds that commit, signs the files and records one numbered attempt in `~/.cobra-ui/central`: the bundle, its SHA-256, the commit and the hash of each file. It uploads nothing.
2. `… upload` sends the recorded bundle to Central, which only checks it.
3. `… status --wait` asks until Central has checked it, and shows any errors.
4. `… publish` publishes the bundle after you type the version.
5. `… status --wait` asks until the state is `PUBLISHED`.
6. `… finish` compares every public file with the recorded hashes. New files can take a while to appear. Run it again until it passes.

After an interruption at any point, start with `status`. It asks Central and names the next step. An attempt's bundle never changes, and every retry sends the same bytes.

| State found | What the command may do |
| --- | --- |
| Nothing uploaded | `upload` sends the recorded bundle |
| Upload interrupted, no deployment ID saved | It stops. Look in the Central Portal for a deployment with the attempt's name, which `status` shows. If it is there, run `resolve --found ID`. If not, run `resolve --not-found`, and `upload` sends the same bundle again. The command also reads Central's own list and refuses "not found" when the deployment is in it. |
| Upload lost: interrupted, and answered with "not found" | It may still appear, so there can be no new attempt. `upload` sends the same bundle again. If the lost one appears later, `resolve --found ID` records it too. If Central does not accept the bundle and the lost one never appears, use the next version |
| More than one deployment of the same bundle | `drop`, one at a time, until one is left. `publish` refuses before that |
| `PENDING` or `VALIDATING` | `status` asks again |
| `VALIDATED` | `publish` or `drop`, after you confirm. A confirmed drop retires the attempt, unless another deployment or a lost upload is left |
| `FAILED` | `status` shows the errors. After `drop`, a corrected bundle can be a new attempt, unless another deployment or a lost upload is left |
| Drop requested, not confirmed | `status` asks again. `drop` never repeats the request. If Central keeps the deployment, drop it in the Central Portal. No new attempt until it is gone |
| `PUBLISHING`, or an interrupted publish request | `status` asks again. Nothing is uploaded. `publish` never repeats the request, and `drop` is refused. If Central keeps reporting `VALIDATED`, publish that deployment in the Central Portal |
| `PUBLISHED`, or the version is already on Central | `finish` compares the public files. If one differs, or is still missing after a day, stop and use a new version |

A version can have a new attempt only while nothing is published and after the earlier attempt is retired. `prepare` checks both. The record in `~/.cobra-ui/central/X.Y.Z` is the only one, so run every command for a version on the same Mac and account. If the record is lost after an upload was started, do not run `prepare` for that version again: Central may still receive the earlier bundle. Drop what the Central Portal shows for it, and use the next version.

An attempt is retired only when Central has none of its deployments any more and no upload of it is lost.

- **New token:** replace the file. The same attempt continues.
- **New signing key:** it needs a new attempt, so `prepare` with the new key retires the earlier one first. It waits while that is `PENDING` or `VALIDATING`, and drops it when it is `VALIDATED` or `FAILED`, after you confirm. When it is `PUBLISHING` or `PUBLISHED`, use the new key from the next version.
- **An account without rights to the namespace:** Central refuses the upload, and the command stops.

### After publication (required)

1. Install from Central in a new project with an empty Gradle cache: `python3 check_install.py --output /tmp/cobra-ui-central new-app --version X.Y.Z`
2. Check that the older versions still install: `python3 check_install.py --output /tmp/cobra-ui-old-after old-releases`. The commits, `maven-v*` tags and GitHub releases of 0.2.0, 0.2.1 and 0.2.2 must stay as they are.
3. Record the results of `finish` and of both checks in the version's release manifest.
4. After 0.3.0, open a follow-up pull request that removes the 0.2.2 install steps and the "From 0.3.0" marks from the README.
