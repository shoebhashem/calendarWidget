#!/usr/bin/env bash
# Uploads an app bundle to one or more Google Play tracks as a single change.
#
#   play-upload.sh <bundle.aab> <release name> <track>[,<track>...]
#
# Needs PLAY_SERVICE_ACCOUNT (the service account's JSON key). PLAY_RELEASE_STATUS is "completed"
# unless set to "draft".
#
# Play cancels a review in progress when a new version arrives, unless it is told not to. This script
# tells it not to, so that everyday uploads never send the closed test or a public release back to
# the end of Google's queue. It then exits with code 3 and Play is unchanged.
set -euo pipefail

bundle=$1 release_name=$2 tracks=$3
package=com.calendarwidget.android
host=${PLAY_API_HOST:-https://androidpublisher.googleapis.com}
api=$host/androidpublisher/v3/applications/$package/edits
reply=$(mktemp)
trap 'rm -f "$reply"' EXIT

# call <what> <curl arguments>: leaves the answer in $reply, returns 1 on an error answer.
call() {
  local what=$1 code
  shift
  # The token goes in through a file descriptor, so it never shows up in the process list.
  code=$(curl -sS --max-time 600 -o "$reply" -w '%{http_code}' \
    -K <([ -z "${token:-}" ] || printf 'header = "Authorization: Bearer %s"\n' "$token") "$@") || code=000
  [[ $code == 2* ]] && return 0
  echo "$what failed with HTTP $code" >&2
  return 1
}

fail() {
  local message
  message=$(jq -r '.error.message? // .error_description? // empty' "$reply" 2>/dev/null | tr '\n' ' ') || true
  echo "::error::${message:-Google Play gave no reason}"
  exit 1
}

base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

account() { jq -er "$1" <<<"$PLAY_SERVICE_ACCOUNT"; }

now=$(date +%s)
token_uri=$(account .token_uri)
claims=$(jq -nc --arg iss "$(account .client_email)" --arg aud "$token_uri" --argjson now "$now" \
  '{iss: $iss, aud: $aud, scope: "https://www.googleapis.com/auth/androidpublisher", iat: $now, exp: ($now + 1800)}')
unsigned=$(printf '{"alg":"RS256","typ":"JWT"}' | base64url).$(printf '%s' "$claims" | base64url)
signature=$(printf '%s' "$unsigned" | openssl dgst -sha256 -sign <(account .private_key) -binary | base64url)
call "Signing in" --data-urlencode grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer \
  --data-urlencode "assertion=$unsigned.$signature" "$token_uri" || fail
token=$(jq -er .access_token "$reply")
[ -z "${GITHUB_ACTIONS:-}" ] || echo "::add-mask::$token"

call "Starting the change" -X POST -H 'Content-Length: 0' "$api" || fail
edit=$(jq -er .id "$reply")

call "Uploading the bundle" -X POST -H 'Content-Type: application/octet-stream' --data-binary "@$bundle" \
  "$host/upload/androidpublisher/v3/applications/$package/edits/$edit/bundles?uploadType=media" || fail
version=$(jq -er .versionCode "$reply")

for track in ${tracks//,/ }; do
  body=$(jq -nc --arg track "$track" --arg name "$release_name" --arg version "$version" \
    --arg status "${PLAY_RELEASE_STATUS:-completed}" \
    '{track: $track, releases: [{name: $name, versionCodes: [$version], status: $status}]}')
  call "Adding it to the track $track" -X PUT -H 'Content-Type: application/json' --data "$body" "$api/$edit/tracks/$track" || fail
done

if ! call "Publishing the change" -X POST -H 'Content-Length: 0' "$api/$edit:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"; then
  if jq -e '[.error.details[]?.reason?] | index("CHANGES_ALREADY_IN_REVIEW")' "$reply" >/dev/null 2>&1; then
    call "Discarding the change" -X DELETE "$api/$edit" || true
    echo "Google is reviewing an earlier version, so nothing was changed on Play."
    exit 3
  fi
  fail
fi
echo "Version $release_name (build $version) is on: $tracks"
