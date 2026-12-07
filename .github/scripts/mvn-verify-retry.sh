#!/usr/bin/env bash
# Re-run `mvn verify` when a repository transfer fails before tests start.
#
# Maven 3.9's HTTP transport already retries 429 and 503, but only three times
# (5s, 10s, 15s). On a cold cache the matrix jobs download together, and that
# window is long enough for every retry to be rejected. .mvn/maven.config raises
# the in-process count. This script is the backstop: if Maven still exits before
# Surefire starts, wait and try the whole build again.
#
# A failure after the Surefire banner is a test or plugin failure and is not
# retried. MVN_VERIFY_ATTEMPTS (default 3) and MVN_VERIFY_DELAY_SCALE (default 1,
# set to 0 to skip the sleep) are for the caller.

set -euo pipefail

attempts="${MVN_VERIFY_ATTEMPTS:-3}"
if ! [[ "$attempts" =~ ^[1-9][0-9]*$ ]]; then
  echo "MVN_VERIFY_ATTEMPTS must be a positive integer" >&2
  exit 2
fi

log="$(mktemp)"
trap 'rm -f "$log"' EXIT

# Transient repository failures only. A missing artifact (404) or a compile
# error does not match, so those still fail on the first attempt.
transient='status code: (408|429|500|502|503|504)|Too Many Requests|Connection reset|Connection timed out|Connect timed out|Connection refused|UnknownHostException|NoRouteToHostException|SocketTimeoutException|Premature end of Content-Length|SSL peer shut down incorrectly|Remote host terminated the handshake'

for attempt in $(seq 1 "$attempts"); do
  set +e
  mvn -B -ntp verify >"$log" 2>&1
  code=$?
  set -e
  cat "$log"
  if [ "$code" -eq 0 ]; then
    exit 0
  fi
  if [ "$attempt" -eq "$attempts" ]; then
    echo "Maven verify failed on attempt ${attempt}/${attempts}." >&2
    exit "$code"
  fi
  if grep -q 'T E S T S' "$log"; then
    echo "Maven failed after tests started; not retrying." >&2
    exit "$code"
  fi
  if grep -E -q "$transient" "$log"; then
    delay=$((attempt * 30))
    if [ "${MVN_VERIFY_DELAY_SCALE:-1}" = "0" ]; then
      delay=0
    fi
    echo "Repository transfer failed (attempt ${attempt}/${attempts}); retrying in ${delay}s." >&2
    sleep "$delay"
    continue
  fi
  echo "Maven failed for a non-transfer reason; not retrying." >&2
  exit "$code"
done
