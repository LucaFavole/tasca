#!/usr/bin/env bash
# Runs some of the UI tests on the simulator $UDID from the build in $XCTESTRUN, and keeps what they saved under
# $OUT/<name>/, one folder per test, with the log in $OUT/logs/ and the results for the summary in $OUT/results/.
# Usage: run-tests.sh <name> <strict|retry|advisory> <test>...
# Each test is an -only-testing filter: a target, a target/class, or a target/class/method, such as
# TascaFullTests/AppSpike. With ONLY set, only the tests inside it run. "strict" fails the step when a test fails;
# "retry" runs a failed test once more first, for tests that leave nothing behind; "advisory" never fails the step.
set -o pipefail
name=$1 mode=$2
shift 2
here=$(dirname "$0")

if [ -n "$ONLY" ]; then
  kept=()
  for test in "$@"; do
    case "$ONLY" in "$test" | "$test"/*) kept+=("$ONLY") ;; esac
    case "$test" in "$ONLY"/*) kept+=("$test") ;; esac
  done
  if [ ${#kept[@]} -eq 0 ]; then
    echo "$name: nothing inside $ONLY, skipped"
    exit 0
  fi
  set -- "${kept[@]}"
fi

args=()
for test in "$@"; do args+=("-only-testing:$test"); done
if [ "$mode" = retry ]; then args+=(-retry-tests-on-failure -test-iterations 2); fi

mkdir -p "$OUT/logs" "$OUT/results"
result="$RUNNER_TEMP/$name.xcresult"
attachments="$RUNNER_TEMP/$name-attachments"
rm -rf "$result" "$attachments"
xcodebuild test-without-building -xctestrun "$XCTESTRUN" -destination "id=$UDID" "${args[@]}" -resultBundlePath "$result" \
  < /dev/null 2>&1 | tee "$OUT/logs/$name.log" | grep -E "Test Case|error:|\*\* TEST"
status=${PIPESTATUS[0]}

xcrun xcresulttool get test-results tests --path "$result" > "$OUT/results/$name.json" || echo "$name: no results"
xcrun xcresulttool export attachments --path "$result" --output-path "$attachments" > /dev/null || echo "$name: no attachments"
python3 "$here/attachments.py" "$attachments" "$OUT/$name"

if [ "$mode" = advisory ]; then exit 0; fi
exit "$status"
