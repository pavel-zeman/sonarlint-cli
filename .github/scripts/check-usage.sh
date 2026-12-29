#!/usr/bin/env bash
# Runs the given launcher without arguments and checks that the tool prints its usage and returns the exit code 1
# Usage: check-usage.sh <command> [arguments]
set -uo pipefail

output="$("$@" 2>&1)"
exit_code=$?
echo "$output"
if [ "$exit_code" -ne 1 ] || ! grep -q "^Usage: " <<< "$output"; then
  echo "::error::The tool did not print its usage, exit code: $exit_code"
  exit 1
fi
