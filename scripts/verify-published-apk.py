"""Check the rolling drebin451 project against the signed APK from this job."""

import hashlib
import http.client
import json
import os
import sys
from pathlib import Path
from urllib.parse import quote
from uuid import UUID


def readback(path: str, limit: int) -> bytes:
    # Keep the API key on the trusted host, even if a download responds with a redirect.
    connection = http.client.HTTPSConnection("api.drebin451.com", timeout=90)
    try:
        connection.request("GET", path, headers={"X-API-Key": os.environ["DREBIN_API_KEY"]})
        response = connection.getresponse()
        if response.status != 200:
            raise SystemExit(f"Drebin451 read-back failed: HTTP {response.status}")
        data = response.read(limit + 1)
        if len(data) > limit:
            raise SystemExit("Drebin451 response exceeded the expected size")
        return data
    finally:
        connection.close()


def verify(apk: Path, version: str) -> None:
    app_id = os.environ["APP_ID"]
    release_id = str(UUID(os.environ["RELEASE_ID"]))
    if not app_id.endswith(":drebin451"):
        raise SystemExit("Unexpected Drebin451 project")
    releases = f"/v1/apps/{quote(app_id, safe='')}/releases"
    page = json.loads(readback(f"{releases}?pageSize=2", 64 * 1024))
    if len(page["items"]) != 1 or page.get("nextPageToken"):
        raise SystemExit("Expected exactly one release in the drebin451 project")
    release = page["items"][0]
    expected = {"id": release_id, "appId": app_id, "projectId": "drebin451", "versionName": version}
    if any(release.get(k) != v for k, v in expected.items()):
        raise SystemExit("The remaining release does not match this build")

    file, = release["files"]
    size = apk.stat().st_size
    if file["fileName"] != apk.name or file["fileSizeBytes"] != size:
        raise SystemExit("Published file metadata does not match the signed APK")
    file_id = UUID(file["id"])
    downloaded = readback(f"{releases}/{release_id}/files/{file_id}/download", size)
    digest = hashlib.sha256(downloaded).hexdigest()
    if len(downloaded) != size or digest != hashlib.sha256(apk.read_bytes()).hexdigest():
        raise SystemExit("Downloaded APK does not match the signed APK")
    receipt = f"Verified drebin451 sole release {release_id}, {size} bytes, SHA-256 {digest}"
    print(receipt)
    with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a") as summary:
        print(receipt, file=summary)


if __name__ == "__main__":
    verify(Path(sys.argv[1]), sys.argv[2])
