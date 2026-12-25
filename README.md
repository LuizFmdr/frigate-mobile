# Frigate Mobile: an Android app for Frigate NVR

An unofficial, **native** Android client for [Frigate](https://frigate.video), the open-source NVR with real-time
object detection. Written in Kotlin with Jetpack Compose and Material 3. It isn't a web wrapper: the app talks to your
Frigate server's API directly, with no cloud service in between and no tracking.

This is a fork of [revocx35/frigate-mobile](https://github.com/revocx35/frigate-mobile) 1.5.0. It has its own
application id, so it installs next to the original and shares no data with it. The
[changelog](fastlane/metadata/android/en-US/changelogs/11.txt) lists what is different.

<p>
  <img src="docs/screenshots/cameras.png" width="200" alt="Cameras">
  <img src="docs/screenshots/live.png" width="200" alt="Live view and camera switches">
  <img src="docs/screenshots/review.png" width="200" alt="Review queue">
  <img src="docs/screenshots/review_detail.png" width="200" alt="Review item with playback">
</p>
<p>
  <img src="docs/screenshots/timeline.png" width="200" alt="Activity timeline: people red, animals yellow">
  <img src="docs/screenshots/recording.png" width="200" alt="Recording playback">
  <img src="docs/screenshots/system.png" width="200" alt="System and settings">
  <img src="docs/screenshots/certificate.png" width="200" alt="Certificate check on first sign-in">
</p>

## Features

- **Cameras:** all cameras live (each camera's go2rtc sub stream, muted, only the cards on screen), or a still frame
  every 2 s for cameras without go2rtc, on mobile data, or with "Live camera grid" off; online status, recording and detection badges.
  A card scrolled off and back, or the grid after a look at a camera or another tab, shows its picture at once and
  the video carries on; a camera off screen for more than 10 s stops streaming. One column of big pictures or two of
  smaller ones (more on wide screens); the Review tab shows how many alerts are unreviewed.
- **Live view:** the camera's own stream through Frigate's go2rtc (full resolution and frame rate, optional sound:
  cameras' G.711 audio arrives as FLAC that Android can't decode, so the app decodes it itself, and raises the
  usually very quiet camera sound automatically),
  with a choice between the camera's streams (e.g. main/sub). Cameras without a go2rtc stream fall back to Frigate's
  MJPEG feed (three quality levels, optional detection boxes). The picture stays on screen while the switches and
  activity below it scroll (beside them in landscape), so PTZ moves can be watched. Full screen in landscape with
  pinch and double tap to zoom; streams while open and for 10 s after.
- **Two-way audio:** tap the microphone on a camera with a speaker to talk through it, tap again to stop (like
  Frigate's web UI: WebRTC to go2rtc's backchannel). Shown when Frigate's go2rtc reports the camera can receive audio,
  e.g. a Tapo (`tapo://` source with the TP-Link cloud password), an XMeye/DVRIP camera (`dvrip://…?backchannel=1`) or
  an ONVIF camera with an audio backchannel. For a Tapo, give the `tapo://` source its own go2rtc stream (e.g.
  `c212_talk: [tapo://…@192.168.1.64]`) instead of adding it to the live stream: the app finds it by the camera's
  address, and go2rtc can hang when a live stream mixes RTSP and `tapo://`. Needs go2rtc's WebRTC port (8555)
  reachable from the phone and listed in `go2rtc: webrtc: candidates` (e.g. `- 192.168.1.10:8555`, plus `stun:8555`
  for use away from home with 8555 forwarded on the router), or a VPN.
- **PTZ (ONVIF):** hold the arrows to pan/tilt, zoom in/out, go to presets; also as an overlay in full screen.
  Shown for cameras with `onvif` configured in Frigate.
- **Review:** alerts and detections (Frigate 0.14+ review items), newest first, grouped by day, filtered to
  unreviewed items and by camera, with unreviewed counts and large thumbnails that show the length. "Mark all as
  reviewed".
- **Review item:** plays the recording around the activity (seekable HLS), lists tracked objects with score, zones
  and snapshots, and marks the item reviewed, like the web UI.
- **Timeline:** a camera's activity as a vertical timeline under a recording player, newest on top: motion bars,
  people in red, animals in yellow, other objects in blue, labelled. A yellow line marks the moment being played and
  moves with it; drag it or tap the timeline to jump; pinch or +/- to zoom (a minute to two days); scroll for older.
- **Recordings:** a camera's recordings by day, one tile per hour with its events; tap an hour to play it.
- **Camera switches (admins):** object detection, recording, snapshots and audio detection (needs Frigate 0.17+,
  which added the REST endpoint for them). Switching recording off asks first.
- **System:** Frigate version and update notice, uptime, detector inference speed, CPU/GPU load, storage use and
  per-camera FPS, then the settings, in groups.
- **Notifications (optional):** new unreviewed alerts (optionally detections) with thumbnail, checked about every 15
  minutes (Android can delay this to save battery). Thumbnails are hidden on the lock screen. The app tells you when
  the checks stop, because the session ended or the server's certificate changed.
- **App icon:** the built-in camera or frigate-bird icon (changes the launcher icon), or your own image, shown
  in the app and addable to the home screen as a shortcut (Android doesn't let apps use an arbitrary image as their
  launcher icon).
- Light/dark theme; Material You colors from the wallpaper, or the app's own. A side rail in landscape and on tablets.

## Install

This fork has no published release yet: build the APK (see [Building](#building)) and install it (Android 8.0+).
Enter your Frigate address, e.g. `https://192.168.1.10:8971` (Frigate's authenticated TLS port) or the HTTPS address
of your reverse proxy, and sign in with a Frigate user. Leave username and password empty if your Frigate has
authentication turned off.

On first sign-in to a server with Frigate's own self-signed certificate, the app shows the certificate's SHA-256
fingerprint. Compare it with the server's before trusting it:

```sh
openssl s_client -connect <host>:8971 </dev/null 2>/dev/null | openssl x509 -noout -fingerprint -sha256
```

Frigate makes a new certificate when its container is recreated, unless `/etc/letsencrypt/live/frigate` is a volume. The
app then shows the new fingerprint next to the old one and goes on when you trust it. If you tap Cancel to compare first,
it asks again when you refresh or come back to the app.

Tested against **Frigate 0.18.3** (live, end to end). The API it uses exists since 0.14; camera switches need 0.17+.

## Security

- **HTTPS only.** Passwords, session tokens and camera video never travel in cleartext; plain `http://` addresses
  (Frigate's unauthenticated port 5000) are refused.
- Self-signed certificates are trusted only after you confirm the fingerprint, and only that exact certificate, only
  for that host. Certificates from the authorities Android trusts are accepted as well.
- The session cookie and the password are only sent to your Frigate server. The app does not follow redirects.
- The session token and, unless you switch "stay signed in" off, your password are encrypted with a key from the
  Android Keystore that never leaves the device. App backups are disabled. Signing out forgets both.
- On Android 17+ the app asks for the local network ("Nearby devices") permission when your server is on your LAN.

See [ARCHITECTURE.md](ARCHITECTURE.md) for the threat model.

## Building

JDK 21 and the Android SDK (compileSdk 37):

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

`./gradlew :app:assembleRelease` builds a signed APK when `keystore.properties` (ignored by git) names your key.

Live tests against a disposable Frigate in Docker: `eval "$(scripts/dev-frigate.sh up)"`, rerun the tests, then
`scripts/dev-frigate.sh down`. Details for contributors (and AI agents) are in [AGENTS.md](AGENTS.md).

## License

MIT. Frigate is a trademark of its owners; this project is not affiliated with or endorsed by the Frigate project.
