#!/usr/bin/env bash
# Restarts the simulator $UDID, keeping its apps and data, so that a group of tests starts with no lock, alert or
# overlay left by the group before it.
set -e
xcrun simctl shutdown "$UDID" || true
xcrun simctl boot "$UDID"
xcrun simctl bootstatus "$UDID" -b
