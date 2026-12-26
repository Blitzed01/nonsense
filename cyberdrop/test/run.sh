#!/bin/sh
# Tests of the look, Skin.java and Guard.java, with nothing but a JDK (17 or newer): no Android, no library, a few seconds.
# Prints what is wrong and ends with 1 then.
cd "$(dirname "$0")" || exit 2
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
src=../app/src/app/cyberdrop
out=$(mktemp -d) || exit 2
trap 'rm -rf "$out"' EXIT
javac --release 17 -encoding UTF-8 -d "$out" $src/Skin.java $src/Guard.java SkinTest.java GuardTest.java || exit 2
bad=0
java -cp "$out" app.cyberdrop.SkinTest $src/Look.java || bad=1
java -cp "$out" app.cyberdrop.GuardTest || bad=1
exit $bad
