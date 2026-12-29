# Drebin451

[![Download the Android app](https://img.shields.io/badge/Download-APK-4c1)](https://github.com/Commit451/Drebin451/releases/latest/download/Drebin451.apk)

Share a build of your app, game, or project with one link. Upload a DMG, EXE, IPA, APK,
ZIP or any other single file up to **1 GiB**. For a folder or several files, make a ZIP first.
Drebin451 distributes the file as uploaded; it doesn't run, unpack, sign or convert it.

## Share a project

1. Sign in at [Drebin451.com](https://drebin451.com) or in the Android app. Choose **Upload file**.
2. For non-APKs, pick a project name, stable project ID and optional version label. For APKs,
   Drebin451 reads the package, version, label and launcher icon automatically.
3. Open the project menu to **Add icon**, **Change icon**, **Remove icon** or **Share project**.
   Anyone with the link can preview the name and icon. Downloads require sign-in.
4. Choose **Upload version** inside the project next time, even if the filename changes. The project
   link stays the same. Use a link to a specific release only if you plan to keep that build.

Web browsers download all file types. On Android, **Install** is available for APKs and **Save as…**
for other files. Device-specific packaging and installation requirements still apply.

## Publish a rolling macOS build

Create an API key in Settings and save it as an Actions secret named `DREBIN_API_KEY`.
Place this step after the build in your GitHub workflow:

```yaml
- name: Publish the latest Mac build
  uses: Commit451/drebin451-release@70d60f90dcd5a2790991ebfeda70cc96c3c9bf6a
  with:
    api-key: ${{ secrets.DREBIN_API_KEY }}
    file-path: dist/MyGame.dmg
    project-id: my-game-macos
    project-name: My Game for Mac
    version-name: "Build ${{ github.run_number }}"
    keep-latest: true
```

**`keep-latest` retires every previous build in this project**, not just files with the same
extension. Give each platform or release channel its own ID if it needs a separate rolling build.
Omit the flag to keep history, or use `replace-version-id` instead to replace just one build.
Existing `apk-path` workflows continue to use Android manifest metadata.

See the [release action](https://github.com/Commit451/drebin451-release) for inputs including `icon-path`
and `note`, the [build API](docs/builds.md) for upload, download, replacement and deletion examples,
and [BUILD.md](BUILD.md) for development and verification.

## License

Drebin451 is available under the MIT license. See the LICENSE file for more info.

\ ゜o゜)ノ
