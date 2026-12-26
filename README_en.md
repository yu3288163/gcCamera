<p align="center">
  <img src="screenshots/icon.png" width="120" alt="Engineering Watermark Camera icon" />
</p>

<h1 align="center">Engineering Watermark Camera · Android</h1>

<p align="center">
  Version 1.0.7 (versionCode 107) · applicationId com.sy.camera · in-place upgrade compatible
  <br/>
  <a href="README.md">中文说明</a>
</p>

A second-generation engineering watermark camera built on the engCamera layout and fully integrated with the legacy `com.sy.camera` backend. It keeps engCamera's viewfinder, collage, gallery and settings UX while aligning the watermark card and business workflows with the legacy engineering camera. Signed with the original key so existing installs can be upgraded directly.

![Main screen](screenshots/主界面.png)

## Version & updates

**Settings → About** displays the current version (version name + versionCode) and talks directly to the backend version endpoint `GET /api/v1/version/check?version_code=<current version code>`:

- Shows the active server line and check status; **Check for updates** always performs a live request instead of relying on the daily cache.
- When a new version is published, shows the version name, release notes and a **Force update** flag; **Download & install** tries the primary and fallback APK URLs in order.
- Shows **Already up to date** when current, and a clear failure hint when the backend is unreachable.

## Core features

- **Legacy engineering watermark**: uses the original `WatermarkView` and the default blue-header "工作记录" card; supports template library, personal/team templates, backend fields and custom fields. A 16-character HMAC anti-forgery code and verification entry are burned into the bottom-right corner without duplicating inside the card.
- **Offline anti-forgery queue**: when not signed in or offline, tickets are saved locally with deduplication and automatically reported to `/api/v1/antifake/report` once signed in or back online.
- **Personal / team mode**: personal mode is the default after login and pinned first; team mode locks the backend template with a hint to prevent accidental switching to local templates. Backend project fields support searchable suggestions, custom input and one-tap clear.
- **Construction / acceptance capture**: a top-left capsule on the viewfinder toggles between the two modes in team mode, remembered per team. Maps to backend `template_config.acceptance_title` and uploads `source=construction|acceptance`; all other template settings are shared.
- **Safety disclosure**: available from the project group panel after login, with in-app capture, worker tags, batch upload and supplemental upload. Uses the standard central circular shutter; thumbnails can be tapped to zoom.
- **Location & EXIF**: location is acquired in the background continuously; the coordinates switch only controls whether they appear on the watermark. EXIF GPS is always preserved in the original file. Navigation QR codes and coordinate-based navigation are supported.
- **Gallery & collage**: add watermarks to existing gallery photos, collage templates with custom fields, and swipeable/zoomable photo viewers everywhere.

![Project groups](screenshots/工程组.png) ![Watermark editor](screenshots/水印编辑器.png)

- **Backend lines**: three built-in lines (Primary / Backup / LAN) selectable in the workspace, plus a custom address. The UI only shows line names and never exposes backend URLs.

## Backend integration

Business requests go to `/api/v1/*` with the bare `token` issued by the backend; `401/402` clears the session automatically. Covered endpoints include login/registration, teams and project profiles, media upload/query, templates, safety disclosure, anti-forgery reporting/verification, version checks and super-admin authorization.

## Build & install

```bash
# In-place release build (com.sy.camera / 1.0.7 / original signing key CN=yu3288163)
./gradlew assembleRelease --offline

# Coexist test build (com.sy.camera.test / 1.0.7-test, installable alongside release)
./gradlew assembleRelease -Pcoexist=true --offline
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`; the coexist build can be copied to `gcCamera-coexist-test.apk`. R8 code shrinking is enabled for release (resource shrinking is off), yielding an ~15 MB APK, of which ~9 MB is bundled font assets.

The source namespace stays `com.engcamera`; `applicationId` switches between release and coexist package names. Signing config is read from `gradle.properties` and `local.properties` — never commit private keys.

## Source layout

- `app/src/main/java/com/engcamera/camera`: viewfinder, capture confirmation, settings drawer and About/version dialog
- `app/src/main/java/com/engcamera/legacy`: legacy watermark bridge, field editing and template builder
- `app/src/main/java/com/sy/camera`: ported `WatermarkView`, anti-forgery algorithm, coordinate transform and preferences
- `app/src/main/java/com/engcamera/backend`: API client, upload queue, anti-forgery queue and APK updater
- `app/src/main/java/com/engcamera/workspace`: workspace (account, team, media, safety disclosure, sync, super admin)
- `app/src/main/java/com/engcamera/util`: EXIF GPS, map navigation and swipeable photo viewer

## License

[MIT](LICENSE)

Bundled Noto Sans SC fonts are distributed under the [SIL Open Font License 1.1](app/src/main/assets/fonts/OFL-NotoSansSC.txt).
