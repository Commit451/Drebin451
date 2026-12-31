# Projects, releases and files

Use `https://api.drebin451.com/v1` with `X-API-Key` from trusted automation or a Firebase bearer
token from a signed-in client. API keys can modify and delete releases. Store them as secrets,
never in a download URL. A project belongs to one account. It has one stable share link and a
history of releases. A release has one name, one note, one link and independently addressable files.

## Publish a release

Use **one** `multipart/form-data` POST to `/releases`. Send UTF-8 text fields first, then each
file as a separate `files` part. Use HTTP/2 for large uploads. For example:

```sh
base=https://api.drebin451.com/v1
curl --http2 --fail-with-body "$base/releases" \
  -H "X-API-Key: $DREBIN_API_KEY" \
  --form-string 'projectId=orbit' \
  --form-string 'projectName=Orbit' \
  --form-string 'versionName=2.0 beta' \
  --form-string 'note=Added controller support' \
  -F 'files=@dist/Orbit.dmg' \
  -F 'files=@dist/Orbit.apk' \
  -F 'files=@dist/Orbit.ipa' \
  -F 'files=@dist/Quick start.pdf'
```

| Field | Contract |
| --- | --- |
| `projectId` | Required, case-sensitive `[A-Za-z0-9][A-Za-z0-9._-]{0,99}`. Reuse across releases and platforms. The authenticated owner supplies the namespace. |
| `projectName` | Optional display name. Defaults to the existing name or the project ID. |
| `versionName` | Optional release label. Defaults to the filename for one file or `Release YYYY-MM-DD` (UTC) for several. Both labels accept up to 128 characters without control characters. |
| `note` | Optional release notes, up to 2,000 characters. |
| `expectedAppId` | If supplied, require this exact existing project, or reject the upload. |
| `files` | 1–32 non-empty files, up to 1 GiB each, within account quota. Repeat the same field name. Use plain, distinct, portable UTF-8 basenames up to 255 bytes; no paths, quotes, control characters, reserved device names or case-insensitive duplicates. |

The response is the full release. Save `appId`, `id` (the release ID), and `files[].id` for later
requests. `projectId` is the user-chosen ID, not the owner-qualified `appId`. `files[]` includes
`fileName` and `fileSizeBytes`. There is no Android package identity, version code, raw upload
protocol or unauthenticated object URL. Files are never installed or unpacked for distribution.
An APK can supply a missing icon. If extraction, lookup or storage of that automatic icon fails,
the release can still publish without it. File storage, authorization and the release transaction
are still required. A standalone icon edit reports its own errors.

Repeated names for **releases** are allowed. Each normal POST publishes a new release even when
`versionName` matches. To publish together, include all files in the same request. To extend an
existing release, use its ID as shown below.

## Append, retain or replace

| POST URL | Effect | `X-Upload-Policy` on success |
| --- | --- | --- |
| `/releases` | New release; keep history. | `append` |
| `/releases?keepLatest=true` | New release; retire **every earlier release and its files** in this project. | `keep-latest` |
| `/releases?replaceReleaseId=<UUID>` | Replace just that release with a new ID. | `replace` |
| `/releases?addToReleaseId=<UUID>` | Attach one or more files without changing the release ID or order. | `add-files` |
| `/releases?addToReleaseId=<UUID>&replaceFileId=<file UUID>` | Replace exactly one file with a new file ID. Siblings, notes and the release URL remain. | `replace-file` |

Supply `projectId` on every POST. On file edits, omit `projectName`, `versionName` and `note`.
The combined release must still satisfy all file limits. For example, to add the Windows build later:

```sh
curl --http2 --fail-with-body "$base/releases?addToReleaseId=$release_id" \
  -H "X-API-Key: $DREBIN_API_KEY" --form-string 'projectId=orbit' -F 'files=@dist/Orbit.exe'
```

Mutually exclusive options and invalid filenames return 400; missing targets return 404; quota
errors return 402. The server stages all files under unique keys before committing release rows,
project metadata and net quota in one transaction. Rejected uploads don't delete the previous
release. Old objects are removed after commit; storage reconciliation can retry failures. Only
bytes removed by this operation offset incoming storage. The last successful publish wins, not the
highest version label or CI run number. Serialize rolling jobs when order matters. If a connection
fails before you get confirmation, inspect the release list before retrying.

## Share and download

Use **Share project** or `https://drebin451.com/app/{shareId}` for a rolling link. Find `shareId`
with `GET /apps/{appId}`. A release link ends in `/releases/{releaseId}` and opens that release;
it grants access to the same project, not just one file. The public preview shows the name and icon.
Users sign in and open the share or receive access through an organization. Retired links no longer identify a
current release. **Never distribute an API key to people downloading your app.**

```sh
project="$base/apps/$app_id"
release="$project/releases/$release_id"

# Newest releases first; pass nextPageToken as ?pageToken=... for subsequent pages.
curl --fail-with-body -H "X-API-Key: $DREBIN_API_KEY" "$project/releases"

# One file, unchanged, or the whole release as a streamed ZIP with the original basenames.
curl --fail -H "X-API-Key: $DREBIN_API_KEY" "$release/files/$file_id/download" -o Orbit.dmg
curl --fail -H "X-API-Key: $DREBIN_API_KEY" "$release/download" -o Orbit.zip
```

The ZIP is generated on demand, includes only that release, and does not consume storage quota.
A ZIP supplied as a distribution is an ordinary file inside the download-all archive.

## Organizations

Organizations grant read and download access to selected projects. Use the same authentication
as for releases. Only organization owners can change assignments, manage other people or delete a group.

| Request | Result |
| --- | --- |
| `POST /organizations` with `{"name":"Studio"}` | Returns the organization, including its new `id`. |
| `GET /organizations` | Lists all organizations the caller belongs to, with `isOwner`, `members` and project summaries. |
| `GET /organizations/{id}` | Returns one organization for a participant, otherwise 404. The roster includes each display name and `role`. |
| `POST /organizations/{id}/members` with `{"emailOrId":"<verified email or user UID>","role":"member"}` | Adds an existing user. Omitted roles default to `member`; use `owner` to grant management access. |
| `PATCH /organizations/{id}/members/{uid}` with `{"role":"owner"}` | Sets an existing person's role to `member` or `owner` without changing their project assignments. |
| `DELETE /organizations/{id}/members/{uid}` | Removes a person and detaches their contributed projects. Anyone may leave unless they are the last owner. |
| `POST /organizations/{id}/projects/{projectId}` | Includes an existing project owned by the caller, using the unqualified `projectId`. |
| `DELETE /organizations/{id}/projects/{projectId}` | Stops sharing the caller's project. Use the full `appId` to remove an existing assignment from another contributor. |
| `DELETE /organizations/{id}` | Deletes the organization, not its projects. |

The creator starts as an owner. Multiple owners are allowed; the last owner cannot be demoted
or removed. Adding someone with a different role is rejected; use PATCH to change their role.
Organization ownership never grants write access to another person's releases or their share token.

In `members`, owners see every `uid`. Other participants see their own `uid` and an empty string
for everyone else. This applies only to roster rows: a shared project's `appId` is
`{ownerUserId}:{projectId}`, and project and release responses identify the contributor by
`ownerUserId`. A member ID is an identifier, not a credential.

Membership and assignment changes return 204. `GET /apps` still lists only owned projects and
includes their `organizationIds`. `GET /shared-apps` merges direct and organization shares before
pagination. `sharedVia` contains the viewer's organization names. For organization-only access,
`shareId` is empty and no permanent share is created. `DELETE /shared-apps/{appId}` removes only
a direct grant. Recreating a deleted project with the same ID does not restore any assignments.
Notification links require current access and never create direct shares. Topic subscriptions can
outlast access, so the FCM message contains no project label, release name, notes or invitation.
Android fetches the project and the exact release with authenticated GETs before displaying details.
If access has ended or the release is gone, the alert is suppressed. A temporary lookup failure
shows only a generic alert. Tapping the alert checks access again.

## Owner operations

`PATCH /apps/{appId}` accepts just `projectName` and returns the updated project. The name must be
nonblank and fit on one line (up to 128 characters). This doesn't publish a release or change the
project ID, files, icon, or share links. Omit `projectName` on later uploads (or `project-name` in
the Action) to preserve the edited name; an explicitly supplied name replaces it.

```sh
# Rename the project without creating a release.
curl --fail-with-body -X PATCH -H "X-API-Key: $DREBIN_API_KEY" -H 'Content-Type: application/json' \
  --data '{"projectName":"Orbit Studio"}' "$project"

# Remove one file; returns the updated release. To remove its last file, delete the release.
curl --fail-with-body -X DELETE -H "X-API-Key: $DREBIN_API_KEY" "$release/files/$file_id"

# Delete an entire release and its files (204). The project and share link remain.
curl --fail-with-body -X DELETE -H "X-API-Key: $DREBIN_API_KEY" "$release"

# Add or replace an icon; DELETE the same URL to remove it.
curl --fail-with-body -H "X-API-Key: $DREBIN_API_KEY" -H 'Content-Type: application/octet-stream' \
  --data-binary @icon.png "$project/icon"
```

Use `PATCH /apps/{appId}/releases/{releaseId}/note` with `{"note":"Updated notes"}` to edit the
release note, or DELETE that URL to clear it. Bulk deletion uses `POST /apps/{appId}/releases/batch-delete`
with `{"versionIds":["<release ID>","<release ID>"]}` (up to 100). Inspect `deletedVersionIds` and
`missingVersionIds`. Deleting the **project** instead removes its sharing identity.

Manual icons must be PNG or JPEG, at most 2 MiB and 2048 pixels per side. The server decodes and
saves a PNG up to 512 pixels per side. Both icon operations return the updated project; use its new
`imageUrl` rather than a previously cached URL. Manual choices, including removal, take precedence
over automatic extraction. A separate icon request cannot roll back a published release.
