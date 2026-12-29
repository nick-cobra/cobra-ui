#!/bin/sh
# Builds the sample's Kotlin framework for the configuration and device that Xcode is building.
# Xcode runs this before it compiles Swift.
set -eu
cd "$SRCROOT/../../.."

# Xcode does not read the settings of your shell, so look where Java 21 and the Android SDK usually are.
if [ -z "${JAVA_HOME:-}" ]; then
    homebrew="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
    if java="$(/usr/libexec/java_home -F -v 21 2>/dev/null)"; then
        export JAVA_HOME="$java"
    elif [ -d "$homebrew" ]; then
        export JAVA_HOME="$homebrew"
    else
        echo "error: Java 21 was not found. Install it, or see samples/packaging/README.md." >&2
        exit 1
    fi
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
fi

# With PACKAGING_REPOSITORY the sample uses published packages instead of the library source.
exec ./gradlew -p samples/packaging ${PACKAGING_REPOSITORY:+"-PpackagingRepository=$PACKAGING_REPOSITORY"} \
    --console=plain :shared:embedAndSignAppleFrameworkForXcode
