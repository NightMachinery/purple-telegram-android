#!/usr/bin/env bash
set -euo pipefail

output=$1
java_home=${JAVA_HOME:?}
mkdir -p "$output"
"$java_home/bin/javac" -encoding UTF-8 -d "$output" \
    TMessagesProj/src/main/java/org/telegram/messenger/purple/PurpleVoiceTranscriptPlan.java \
    purple/tests/voice_transcript/PurpleVoiceTranscriptPlanCases.java
"$java_home/bin/java" -cp "$output" org.telegram.messenger.purple.PurpleVoiceTranscriptPlanCases
