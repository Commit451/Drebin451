## Build

The CI test jobs run Android host and JVM unit tests without production credentials:

```shell
./gradlew :app:androidApp:testDebugUnitTest \
  :app:shared:testAndroidHostTest :core:testAndroidHostTest \
  :core:jvmTest :server:test
```

Unit tests don't require a browser, a web distribution or release packages. The PR workflow
also compiles the Wasm client against the example Firebase configuration and runs the
credential-preparation unit tests with synthetic values. The heavier server
packaging check is available separately via `scripts/check-server-secret-packaging.sh`.

Firebase-backed sign-in, production Android signing, deployment, and release publishing require
local credentials. See [docs/secrets.md](docs/secrets.md) for the complete GitHub Actions and local
development setup.

### Local Android release

1. Download your Firebase Android `google-services.json` to
   `app/androidApp/google-services.json`.
2. Put the signing keystore at `app/androidApp/keystore.jks` or set
   `ANDROID_KEYSTORE_PATH`.
3. Add the following to ignored `local.properties`, `~/.gradle/gradle.properties`, or your shell
   environment:

```properties
ANDROID_KEYSTORE_ALIAS=your-key-alias
ANDROID_KEYSTORE_PASSWORD=your-store-password
ANDROID_KEY_PASSWORD=your-key-password
```

Then build:

```shell
./gradlew :app:androidApp:assembleRelease
./gradlew :app:androidApp:bundleRelease
```

Without signing credentials, release compilation remains available but the release artifact is not
production-signed.

### Android self-updates

Push a stable tag such as `1.2.3` or `v1.2.3`; no version files need editing. Gradle reads
the release ref, drops the optional `v`, and encodes the version as
`major * 1000000 + minor * 1000 + patch` (each part is 0–999, code must be positive).
Local and main builds use the highest reachable stable tag with a `-dev` suffix. Android
reads the resulting `BuildConfig.VERSION_NAME` and `VERSION_CODE` for Settings and updates.

The tag job builds one signed `Drebin451.apk` and publishes that same file to the `drebin451`
project and then to GitHub Releases. The main job publishes a development release in that
project. Both jobs use `keep-latest: true`: each successful publish retires all previous releases
and files in that project, including manual uploads. CI checks that only the new release remains
and that its downloaded APK matches the signed file. GitHub Releases retain the tagged APKs.
Use `DREBIN_API_KEY` for the project owner. Neither job infers identity or version from the package.

On Android, **Settings → Check for updates on startup** defaults to on. **Check for updates**
also works with startup checks off. The checker reads GitHub's latest stable release metadata
without sending account credentials. The update notification opens the official GitHub release
page, not a hard-coded Drebin451 share. It does not install files from hosted projects.

### Shared-link installs

`/app/{shareId}` and `/app/{shareId}/releases/{releaseId}` preview only the project name and
icon. Viewing the project or downloading its files requires sign-in. The public **Download
Drebin451 APK** button uses the same `Drebin451.apk` as About and Settings. Web deployment
checks that this file is available in the latest GitHub release. Deploy the updated site before
the first single-APK tag so the old page never points at a missing asset.

Downloading the APK does not save the share in the browser. After installing, return to the
page and tap **Open in Drebin451**, or reopen the original link. The app keeps the explicit
link in memory through sign-in. Launching from the installer or home screen does not look for a share.

For a device check, start with a signed-out Android browser and a clean install. Verify that
opening from the installer does not launch a browser. Return to the page, tap **Open in Drebin451**
and sign in. Check that the matching project or release opens once, Back shows Home, and
relaunch does not reopen it. Repeat with the original link and a revoked link. Verified App
Links require a signing key listed in `drebin451.com/.well-known/assetlinks.json`.

### Web deployment (Wasm only)

The site requires a browser with WasmGC. Only the web deploy job builds the distribution.
Firebase Hosting serves `app/webApp/build/dist/wasmJs/productionExecutable`. The `webApp.js`
launcher and browser interop scripts are still required to run the Wasm application.

Copy the safe template and replace its placeholders with your Firebase web app settings:

```shell
cp app/shared/firebase-web-config.example.properties \
  app/shared/firebase-web-config.properties
./gradlew :app:webApp:wasmJsBrowserDistribution
```

Firebase web identifiers are public in the deployed browser bundle, but production values are kept
out of the source repository so forks can use their own Firebase project.

### Local build integration test

The normal test suite needs no services. For the opt-in publication test, use an isolated Firestore
emulator and a disposable **local** S3-compatible server (e.g. Moto) with versioning enabled. No
Firebase service account, real storage keys, push notifications or production project are used.
In separate terminals, start:

```sh
gcloud emulators firestore start --host-port=127.0.0.1:18783 --project=demo-drebin451
moto_server -H 127.0.0.1 -p 18784
```

Then from this repository:

```sh
bucket=http://127.0.0.1:18784/demo-drebin-builds
curl -fsS -X PUT "$bucket"
curl -fsS -X PUT -H 'Content-Type: application/xml' \
  --data-binary '<VersioningConfiguration xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Status>Enabled</Status></VersioningConfiguration>' \
  "$bucket?versioning"
RUN_LOCAL_BUILD_TESTS=true FIRESTORE_EMULATOR_HOST=127.0.0.1:18783 \
  B2_ENDPOINT=http://127.0.0.1:18784 B2_BUCKET=demo-drebin-builds B2_REGION=us-east-1 \
  B2_KEY_ID=testing B2_APPLICATION_KEY=testing \
  ./gradlew :server:test --rerun --tests '*LocalBuildIntegrationTest'
curl -fsS "$bucket?versions" # No remaining builds, icons or delete markers on a fresh test bucket.
```

The test also exercises organization access, including additions after joining, removal, and
coexistence with direct links. To test adding by verified email as well as by member ID, run the
Firebase Auth emulator for `demo-drebin451` and export `FIREBASE_AUTH_EMULATOR_HOST` with its
loopback address (e.g. `127.0.0.1:9099`) before running Gradle.

Optionally export `DREBIN_ACTION_ENTRY` pointing to a trusted local `drebin451-release/dist/index.js`
(Node 24) and/or `DREBIN_TEST_APK` pointing to the built Drebin451 debug APK. The same test then
exercises the compiled multi-file HTTP/2 action and/or real APK icon extraction and download. The test
creates isolated users and requires loopback addresses; discard both emulator instances afterwards.

### Release catalog and deployment

Firestore stores each project at `projects/{id}` and its releases in the `releases` subcollection.
Direct grants live in `users/{uid}/sharedProjects` and usage in `users/{uid}.releaseStorageBytes`.
`organizations/{id}.memberIds` includes everyone; `ownerIds` is the subset who can manage the group.
The server also reads legacy `ownerUserId` documents and converts them on the first roster write.
Role changes and removals check the last-owner invariant in the same transaction as the write.
Assignments live on `projects/{id}.organizationIds`; existing projects default to no assignments.
Wait for the `organizationIds` / `updatedAt` / `id` index to be ready before using organization sharing.
Backblaze B2 stores release files and icons under `releases/files/` and `releases/icons/`.
Reconciliation gives staged objects an hour of grace. Firebase Storage is not required.

Deploy the indexes and API before clients. The Android and web jobs wait for the server job when
server paths change. The publishing workflow needs a valid `DREBIN_API_KEY` for its owner and the
pinned release action with `project-id` and `files`. If that account or key is deleted, create a
new key in Settings and replace the Actions secret before publishing again.

For an interactive smoke test, publish a mixed release on web, add another file in Android,
verify that the same release link lists both, and compare the contents of each individual
file and the on-demand ZIP. Remove one file and verify its old URL no longer downloads it.

### Local server

Provide Firebase Admin credentials explicitly, in precedence order:

- `FIREBASE_SERVICE_ACCOUNT_BASE64` — base64-encoded service-account JSON
- `FIREBASE_SERVICE_ACCOUNT` — raw JSON
- `FIREBASE_SERVICE_ACCOUNT_PATH` — path to a local JSON file
- bundled server credentials, when explicitly built by the production workflow

The server does not search the checkout for credentials. Normal server builds contain no
bundled credentials. The trusted GitHub Actions deployment embeds its six runtime keys in the
private server fat jar; see [docs/secrets.md](docs/secrets.md).
