# Drebin451

[![Download the Android app](https://img.shields.io/badge/Download-APK-4c1)](https://github.com/Commit451/Drebin451/releases/latest/download/Drebin451.apk)

Share your app, game or project with one link. A single **release** can include a DMG, APK,
IPA, EXE, source ZIP, instructions or any other files. Recipients can pick the file they need
or choose **Download all (ZIP)** to get the whole release together.

## Share a release

1. Sign in at [Drebin451.com](https://drebin451.com) or in the Android app. Choose **New release**
   and pick one or more files. For a folder, ZIP it first.
2. Choose a stable project ID, a display name, and an optional release name and notes. All platforms
   use the same project ID. Drebin451 never determines your project or version from a package name.
3. Choose **Share project** to share the full history, or **Share release** to open a particular
   release directly. Both links grant project access after sign-in. The public preview shows only
   the project name and icon.
4. Use **Add files** inside a release if another platform is ready later. Use **New release** inside
   the project for the next version. The project link does not change.

Opening a shared link on Android for the first time? Install **Drebin451.apk**, then return to
the page and tap **Open in Drebin451** or reopen the original link. Sign in to see the shared
project or release.

A release holds **1–32 files**, each up to **1 GiB**, subject to account storage. The ZIP is generated
on demand, not stored as an extra copy. An uploaded ZIP stays intact. The Android app offers **Save as…**
for every file and **Install** for individual `.apk` files. Android asks you to confirm the installation
and may first ask you to allow installs from Drebin451. The website only offers downloads.
Drebin451 does not sign or convert distributions.

Open a project and choose **⋮ → Rename project** to edit its display name without publishing a release.
The project ID, files and share links stay the same. From the same menu, **Add icon**, **Change icon**
or **Remove icon** lets the owner customize the image. Use a PNG or JPEG up to 2 MiB and 2048 pixels
per side. An APK can supply the initial icon automatically; manual icon choices take precedence.
Projects without an icon show the first letter of their display name (A–Z, case-insensitive).
Names that start with anything else use the folder-plus icon.

## Share projects with an organization

1. In **Settings → Organizations**, choose **New organization** and give it a name.
2. Expand the organization and check the projects you want to share. Only projects you own
   are available. A project can be shared with more than one organization.
3. Choose **Add member** and enter an existing user's verified email address or the member ID
   they can copy from **Settings → Organizations**. No invitation email is sent.

Members see these projects in **Shared** on the next refresh, including projects you add later.
They can view all releases and download files, but can't publish, edit, delete or generate share
links through membership. Ownership and storage usage stay with you.

Uncheck a project, remove a member, or delete the organization to end access through it. Members
can also leave. Direct link access and other memberships still apply; the same project appears
only once. Deleting an organization never deletes projects or releases.

## Keep one rolling release with GitHub Actions

Create an API key in Settings and save it as an Actions secret named `DREBIN_API_KEY`.
Collect the files on the publishing runner, then publish them in **one step**:

```yaml
- name: Publish the nightly release
  uses: Commit451/drebin451-release@86b1f68ce44e3a7a20d731a3f21bd83ed0a4ce4a
  with:
    api-key: ${{ secrets.DREBIN_API_KEY }}
    project-id: my-game-nightly
    project-name: My Game Nightly
    version-name: "Build ${{ github.run_number }}"
    files: |
      dist/MyGame.dmg
      dist/MyGame.apk
      dist/MyGame.ipa
      dist/MyGame.exe
    keep-latest: true
```

For just a DMG use `files: dist/MyGame.dmg`. Omit `keep-latest` to keep previous releases.
**`keep-latest: true` retires all earlier releases and their files** for this project after the
complete new release succeeds. Don't use it in separate platform jobs: each would replace the
other jobs' files. To add a file later, use `add-to-release-id` instead.

See the [GitHub Action](https://github.com/Commit451/drebin451-release) and the
[release API](docs/builds.md) for uploads, downloads, replacement and deletion.
[BUILD.md](BUILD.md) covers development and deployment.

## License

Drebin451 is available under the MIT license. See the LICENSE file for more info.

\ ゜o゜)ノ
