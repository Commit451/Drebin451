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
fallback setup.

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
the release ref for both APKs, drops the optional `v`, and encodes the version as
`major * 1000000 + minor * 1000 + patch` (each part is 0–999, code must be positive).
Local and main builds use the highest reachable stable tag with a `-dev` suffix. Android
reads the resulting `BuildConfig.VERSION_NAME` and `VERSION_CODE` for Settings and updates.

The tag job uploads the same signed `Drebin451.apk` to Drebin451 **before** publishing it on
GitHub. Keep `DREBIN_API_KEY` pointed at the owner of the official share, and don't rotate
that share ID without updating `SelfUpdate.SHARE_ID`.

On Android, **Settings → Check for updates on startup** defaults to on. Preferences DataStore
keeps the switch, last notified version and permission prompt history in `noBackupFilesDir`,
not the user account. **Check for updates** works even with startup checks off and
can redisplay a dismissed update. Both check the latest published GitHub release without sending
account credentials.
Tapping the update notification opens the official share after sign-in. Unlike ordinary links,
this starts the matching build's download and checks the GitHub asset's SHA-256 before opening
Android's installer. Test with two successive tags: confirm one notification, cancel the installer,
then reopen the ordinary share link and verify it doesn't auto-install.

### Shared-link installs

`/app/{shareId}` (including `/releases/{versionId}`) previews only the label and launcher
icon. Access and downloads still require sign-in. The landing page's download is
`Drebin451-share.apk`, built with `-Pdrebin451.shareInstall=true`. This is the same Android
package, version and signing key as `Drebin451.apk`; only the first-launch browser check differs.
Tagged releases build both. **Publish the first tag with both assets before rolling out the new
landing page.** A push to `main` deploys the server and site, not GitHub release assets.
The web deploy checks the latest release before publishing; if it stops at that check,
publish both assets and rerun the web job.

On Android, tapping Download saves the path in the current browser. It is valid for 30 minutes;
the browser clears it on use or the first visit after expiry. The app retains a received path
privately for up to 24 hours while awaiting sign-in and discards it after use or on sign-out.
On first launch the share build uses the default browser's HTTPS Auth Tab to return the path
once, via a fragment. The browser must have the original storage and verify the installed
signing key against `drebin451.com/.well-known/assetlinks.json`. No clipboard access, device
matching, credentials or per-recipient share IDs in the APK. If storage, verification or Auth Tabs are
unavailable, return to the page and use **Open in Drebin451**, or reopen the original link.

For a device check, start with a clean install on a test phone and use the default Android
browser in a non-private tab. Open a valid share signed out, check the displayed name/icon,
download, install and launch from the installer (without re-tapping the link). Sign in and
verify the matching detail opens once, Back shows Home, and relaunch does not reopen it.
Repeat with a release URL, a revoked link, and a cancelled browser tab. Local unsigned or
debug-signed builds cannot validate the production callback without a matching association.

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

Optionally export `DREBIN_ACTION_ENTRY` pointing to a trusted local `drebin451-release/dist/index.js`
(Node 24) and/or `DREBIN_TEST_APK` pointing to the built Drebin451 debug APK. The same test then
exercises the compiled HTTP/2 action and/or real Android manifest parsing and download. The test
creates isolated users and requires loopback addresses; discard both emulator instances afterwards.

Existing Firestore apps and APKs need no backfill. New upload keys use `builds/`; older `apks/` and
fixed icon keys remain readable. Storage reconciliation covers all three prefixes and skips deletion
of objects less than an hour old, since uploads are staged before metadata commit. Ensure storage
permissions allow reading, listing, writing and deleting object versions. Deploy the API before using
the new client or publishing a new release-action tag.

### Local server

Set Firebase Admin credentials using one of these fallbacks, in precedence order:

- `FIREBASE_SERVICE_ACCOUNT_BASE64` — base64-encoded service-account JSON
- `FIREBASE_SERVICE_ACCOUNT` — raw JSON
- `FIREBASE_SERVICE_ACCOUNT_PATH` — path to a local JSON file
- bundled server credentials, when explicitly built by the production workflow
- ignored `server/src/main/resources/drebin451-firebase-adminsdk.json`

The local JSON file is explicitly excluded from server resources and Docker build context. Normal
server builds contain no bundled credentials. The trusted GitHub Actions deployment explicitly
embeds its six runtime keys in the private server fat jar; see [docs/secrets.md](docs/secrets.md).
