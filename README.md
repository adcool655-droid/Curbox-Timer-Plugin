# Table Presence Timer (Curbox unlock requirement)

Follows curbox-app/workout-unlock v1.0.1: same AIDL, `CurboxClient`, registration and result flow.

## Install
`./gradlew testPlainDebugUnitTest assemblePlainDebug assembleStreamDebug`. APKs: `app/build/outputs/apk/plain/debug/` (no internet permission) and `.../stream/debug/` (adds OBS streaming).

## Set up
1. Fix the phone in place (portrait, front camera).
2. Live tab: allow the camera, box the table, then box your head and torso. Save.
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
- Time counts only while this app or its check screen is visible.
- 2 s in the zone starts counting; 5 s out stops it (those 5 s count).
- Present = box centre in the zone and at least 50% of the zone covered.
- The table box is saved and shown, but does not affect detection.
- Once the target is met, every check passes while the total stands.
- Frames stay in memory. No INTERNET permission.
- Model: SSD MobileNet V2 COCO from google-coral/test_data (Apache-2.0).

## Acceptance test (real device, airplane mode on)
1. Sit in the zone: the timer runs after about 2 s.
2. Lean out: it stops after 5 s.
3. Return: it resumes.
4. Force-stop and reopen: today's total is still there.
5. Cover the lens: UNCERTAIN, no counting.
6. Trigger a block before and after reaching the target: locked, then unlocked.

## Stream to OBS over USB (stream build only)
The stream build adds INTERNET only to serve MJPEG on 127.0.0.1:8080. Nothing is reachable over Wi-Fi, and it is off until you switch it on.
1. Install the stream APK, open the Live tab and switch on "Stream to OBS".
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

## Recalibration delay
The first calibration applies at once. Later ones apply after 24 hours; the old zone stays active until then.
