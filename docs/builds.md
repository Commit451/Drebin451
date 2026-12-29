# Build and project API

Use `https://api.drebin451.com/v1` and an `X-API-Key` header from a trusted runner, or a Firebase
bearer token from a signed-in client. An API key can change icons and delete builds. Keep it in a
secret store, not a URL or a shared script.

## Upload one file

```sh
base=https://api.drebin451.com/v1
file=dist/MyGame.dmg
b64() { printf '%s' "$1" | base64 | tr -d '\r\n'; }

curl --http2 --fail-with-body -X POST "$base/apps" \
  -H "X-API-Key: $DREBIN_API_KEY" \
  -H 'Content-Type: application/octet-stream' \
  -H "X-File-Name-Base64: $(b64 "$(basename "$file")")" \
  -H 'X-Project-Id: my-game-macos' \
  -H "X-Project-Name-Base64: $(b64 'My Game for Mac')" \
  -H "X-Version-Name-Base64: $(b64 'Preview 2')" \
  --upload-file "$file"
```

Send raw bytes. The file must be non-empty and at most 1 GiB, subject to account quota. Use HTTP/2
for large uploads. ZIP multiple files first: archives are one opaque build, not a list of builds.
All `-Base64` headers use standard base64 of UTF-8 bytes.

| Header | Meaning |
| --- | --- |
| `X-File-Name-Base64` | Filename, up to 255 UTF-8 bytes. Directory components are stripped and control characters neutralized. |
| `X-Project-Id` | Case-sensitive ID unique to this account, matching `[A-Za-z0-9][A-Za-z0-9._-]{0,99}`. Reuse this ID across builds. On append it can default to a lowercase slug of the filename stem; supply it explicitly if the stem cannot form one. |
| `X-Project-Name-Base64` | Optional display name. Defaults to the current name or the filename stem on creation. |
| `X-Version-Name-Base64` | Optional version label. Defaults to the filename. Both labels accept up to 128 characters without controls. |
| `X-Upload-Note-Base64` | Optional release note. Stored notes are trimmed and capped at 2,000 characters. |
| `X-Expected-App-Id` | Optional exact `appId` from an earlier response. Fail instead of publishing to a different or missing project. |

APKs use `application/vnd.android.package-archive` and `X-Apk-File-Name-Base64` as before. Their
package, version and label come from the APK, so omit the three project/version metadata headers.
A `.apk` extension (any case) also requires successful APK parsing. All other files, including
`.ipa`, `.exe`, `.dmg`, `.zip` and extensionless files, use the generic flow. Bounded multipart
requests require `Content-Length` and at most 40 MiB total: one `file` part (legacy `apk` for
APKs) plus an optional `note` field. Multiple file parts are rejected.

The response is an `AppVersion`: save its `appId` (internal project ID) and `id` (version ID).
`applicationId` is an Android package name or `project:<id>` for other files. Do **not** include
`project:` in `X-Project-Id`. Generic versions have `contentType: application/octet-stream`
and no Android version code. No object path or download credential is returned.

## Keep one build or replace one version

Change the POST URL above. Policies apply to **this owner's resolved project only**.

| URL | Effect | Successful `X-Upload-Policy` response |
| --- | --- | --- |
| `/apps` | Append; preserve history. | `append` |
| `/apps?keepLatest=true` | Keep only the incoming build. Retires **all** previous files for this ID regardless of extension, version code or upload source. | `keep-latest` |
| `/apps?replaceVersionId=<version UUID>` | Retire that exact build or return 404 without publishing if it is missing. | `replace` |

Do not combine replacement modes. Both require an explicit project ID for non-APKs. Check the
HTTP status and policy acknowledgement before assuming an older server applied the policy.
The server stores new bytes under a unique key before committing the build, quota and retired rows
in one transaction. Only the net storage increase needs free space. Failed validation, storage writes
or quota checks leave the existing build intact. Old objects are deleted after commit; failed cleanup
can be retried by storage reconciliation. In a race the last successful publish wins, not the highest
CI run number. Serialize publishing jobs if order matters. If a response is lost, inspect history
before retrying.

Every upload creates a **new** version ID. Old release links stop working after deletion or
replacement. Share `https://drebin451.com/app/{shareId}` to follow the project across releases.
Find `shareId` via `GET /apps/{appId}` or **Share project**. Share links are not API credentials.

## Download, delete and edit

Use the exact IDs returned as `app_id` and `version_id`. Owners and users who added a share can
list and download builds. Only owners can publish, delete, or change the project icon.

```sh
# List versions. Follow nextPageToken via ?pageToken=... until absent for the full history.
curl --fail-with-body -H "X-API-Key: $DREBIN_API_KEY" "$base/apps/$app_id/versions"

# Download to a local file; the response is always an attachment.
curl --fail -H "X-API-Key: $DREBIN_API_KEY" \
  "$base/apps/$app_id/versions/$version_id/download" -o MyGame.dmg

# Permanently delete one build. Returns 204; the project and share link remain.
curl --fail-with-body -X DELETE -H "X-API-Key: $DREBIN_API_KEY" \
  "$base/apps/$app_id/versions/$version_id"

# Add or replace an icon. DELETE the same icon URL to remove it.
curl --fail-with-body -H "X-API-Key: $DREBIN_API_KEY" -H 'Content-Type: application/octet-stream' \
  --data-binary @icon.png "$base/apps/$app_id/icon"
```

For bulk deletion use `POST /apps/{appId}/versions/batch-delete` with JSON
`{"versionIds":["<id-1>","<id-2>"]}` (up to 100 IDs). Inspect `deletedVersionIds` and
`missingVersionIds`. Do not delete the project to refresh a build: that removes its sharing identity.

Icons are public. Supply a PNG or JPEG of at most 2 MiB and 2048 pixels per side. The server decodes
it and saves a PNG up to 512 pixels per side. Both icon mutations return the updated project; use the
new `imageUrl` rather than an old cached URL. Future APKs do not override a custom icon or an explicit
removal. Icons are separate from builds: a failed icon edit does not roll back a published build.
