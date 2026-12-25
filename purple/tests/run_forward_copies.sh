#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
output="${2:-}"
if [[ "$#" != 2 || "$1" != --output || -z "$output" ]]; then
    echo "usage: $0 --output DIR" >&2
    exit 2
fi

mkdir -p "$output/classes"
javac --release 8 -d "$output/classes" \
    "$root/TMessagesProj/src/main/java/org/telegram/messenger/purple/PurpleForwardCopyPlan.java" \
    "$root/purple/tests/PurpleForwardCopyPlanTest.java"
java -cp "$output/classes" org.telegram.messenger.purple.PurpleForwardCopyPlanTest > "$output/forward-copies.log"
cat "$output/forward-copies.log"
