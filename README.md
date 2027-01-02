# Table Presence Timer (Curbox unlock requirement)

Follows curbox-app/workout-unlock v1.0.1: same AIDL, `CurboxClient`, registration and result flow.

## Install
Each release has two APKs. They can be installed side by side.

| APK | App ID | Internet permission | OBS / webcam streaming |
|---|---|---|---|
| `table-timer-online-*.apk` | `neth.iecal.curboxtablepresence` | Yes | Yes (USB and Wi-Fi) |
| `table-timer-offline-*.apk` | `neth.iecal.curboxtablepresence.offline` | No | No |

### Updates with Obtainium
## Add to Obtainium
- [Online version](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://app/%7B%22id%22%3A%22neth.iecal.curboxtablepresence%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fadcool655-droid%2FCurbox-Timer-Plugin%22%2C%22author%22%3A%22adcool655-droid%22%2C%22name%22%3A%22Table%20Presence%20Timer%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22online%5C%22%7D%22%7D)
- [Offline version](https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://app/%7B%22id%22%3A%22neth.iecal.curboxtablepresence.offline%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fadcool655-droid%2FCurbox-Timer-Plugin%22%2C%22author%22%3A%22adcool655-droid%22%2C%22name%22%3A%22Table%20Timer%20Offline%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22offline%5C%22%7D%22%7D)

Add this repository's URL. Set "Filter APKs by regular expression" to `online` or `offline`.
To follow both, add the URL twice (Obtainium keys apps by app ID).

### Publishing an update
Push a new tag that is higher than the last one, for example `v1.3`. The tag becomes the version name.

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

## Stream to OBS (online build only)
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

## Signing (needed once)
Android installs an update over an app only if both are signed with the same key.
```
keytool -genkeypair -keystore release.jks -alias tpt -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```
Add the repository secrets `KEYSTORE_B64` (that base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.
Back up `release.jks` and never commit it. Losing it forces an uninstall.
Apps installed from earlier builds used a different key, so uninstall those once.
