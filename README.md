# Table Presence Timer (Curbox unlock requirement)

Follows curbox-app/workout-unlock v1.0.1: same AIDL, `CurboxClient`, registration and result flow.

## Install
`./gradlew testDebugUnitTest assembleDebug`. APK: `app/build/outputs/apk/debug/`.

## Set up
1. Fix the phone in place (portrait, front camera).
2. Live tab: allow the camera and record yourself studying (10 min). For studying on the phone, turn on Screen study instead.
3. Summary tab: allow Curbox access, set the target, add the requirement.
4. In Curbox: blocker group → Warning Screen Configuration → Require effort to unlock → Require another app.
5. Don't put this app in a blocker.

## Config keys (this app's own storage; Curbox stores none)
| Key | Default | Meaning |
|---|---|---|
| `target_minutes` | 25 | Used for the next requirement you add (ID `tp1.m<minutes>`) |
| `daily_reset` | true | Total restarts at local midnight |
| `require_present` | true | Must be seated at the moment of unlock |

## Behaviour
- Book study compares you with your own recording. Screen study needs a focus app on screen and you facing it.
- 2 s of studying starts the timer; 5 s without stops it.
- Camera images are not saved; the profile keeps very low-resolution brightness patterns and face angles.

## Stream to OBS
MJPEG on port 8080, off until you switch it on. USB is the default; Wi-Fi is opt-in, needs the key in the shown URL and is not encrypted.
1. Open the Live tab and switch on "Stream to OBS".
2. On the computer: `adb forward tcp:8080 tcp:8080`
3. OBS: add a **Browser** source with URL `http://localhost:8080` (or a **Media Source** with that URL, local file off).
4. Flip it horizontally in OBS if you want a mirror view, then click **Start Virtual Camera**.
Frames carry no overlays. The camera is shared with presence detection, so streaming works only while the Live tab is open.

## Webcam for Discord (Linux, no OBS)
Needs `adb`, `ffmpeg` and `v4l2loopback` (on Fedora, from RPM Fusion).
```
sudo modprobe v4l2loopback devices=1 video_nr=10 card_label="Phone Cam" exclusive_caps=1
echo v4l2loopback | sudo tee /etc/modules-load.d/v4l2loopback.conf
echo 'options v4l2loopback devices=1 video_nr=10 card_label="Phone Cam" exclusive_caps=1' | sudo tee /etc/modprobe.d/v4l2loopback.conf
install -D scripts/pc-webcam.sh ~/.local/bin/pc-webcam.sh
install -D scripts/phone-webcam.service ~/.config/systemd/user/phone-webcam.service
systemctl --user enable --now phone-webcam
```
Pick "Phone Cam" in Discord. Several apps and containers can use it at once. The stream switch in the app is remembered. Open the app once after a reboot.

## Stable signing (updates install over the old app)
```
keytool -genkeypair -keystore release.jks -alias tpt -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```
Add GitHub secrets `KEYSTORE_B64` (that base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Keep `release.jks` backed up, because losing it forces an uninstall. Add this step before the Gradle step:
```
      - name: Restore signing key
        env:
          KEYSTORE_B64: ${{ secrets.KEYSTORE_B64 }}
        run: |
          echo "$KEYSTORE_B64" | base64 -d > "$RUNNER_TEMP/release.jks"
          echo "KEYSTORE_FILE=$RUNNER_TEMP/release.jks" >> "$GITHUB_ENV"
          echo "KEYSTORE_PASSWORD=${{ secrets.KEYSTORE_PASSWORD }}" >> "$GITHUB_ENV"
          echo "KEY_ALIAS=${{ secrets.KEY_ALIAS }}" >> "$GITHUB_ENV"
          echo "KEY_PASSWORD=${{ secrets.KEY_PASSWORD }}" >> "$GITHUB_ENV"
```
The first build with the new key still needs one uninstall.
