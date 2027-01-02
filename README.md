# FocusCam

An unlock requirement for [Curbox](https://github.com/nethical6/curbox): before Curbox opens a
blocked app, you have to put in real study time at your table. The phone's camera watches whether
you are there and studying, and only then tells Curbox to unlock.

Studying is checked on the phone. There is no account, and camera images are not saved.

## How it works

1. You record yourself studying once, so the app learns what that looks like.
2. You set a study target, and the app adds it to Curbox as a requirement called "FocusCam: 25 min".
3. In Curbox, you pick that requirement for a blocker group.
4. You study with the phone watching. The timer runs only while you are studying.
5. When you open a blocked app, Curbox sends you here. If you have met the target, it unlocks.

## Download

Get the APK from the [latest release](https://github.com/adcool655-droid/FocusCam/releases/latest).
There are two versions, and they can be installed side by side.

| APK | Internet permission | OBS and webcam streaming | App ID |
| --- | --- | --- | --- |
| `FocusCam-online-*.apk` | Yes | Yes (USB and Wi-Fi) | `neth.iecal.curboxtablepresence` |
| `FocusCam-offline-*.apk` | No | No | `neth.iecal.curboxtablepresence.offline` |

**Obtainium:** add `https://github.com/adcool655-droid/FocusCam` and set "Filter APKs by regular
expression" to `online` or `offline`.

## Setup

You need Android 8.0 or later with a camera, and Curbox with API version 3 or later.

1. Install FocusCam, open it, and allow the camera.
2. Fix the phone in place, facing you.
3. Tap **Calibration**, then **Record studying**. Study as you normally would for 10 minutes
   (you can finish early after 3). Recording distractions afterwards is optional.
4. Open **Timer setup**, tap **Allow access**, and add the requirement to Curbox.
5. In Curbox, open a blocker group, then **Warning Screen Configuration**.
6. Choose **Require effort to unlock**, then **Require another app**, and pick FocusCam.

**Don't put FocusCam itself in a blocker.** If you do, Curbox can't open it to check your time.

Portrait and landscape are calibrated separately, and so is each camera, rotation and flip setting.

## Features

### Timers

| Timer | What it does |
| --- | --- |
| Reach a study target | Study a set time in the day |
| Study in a time block | Study a set time between two hours, open until the block ends |
| Study X, get Y | Every X of study earns Y of unlocked time |

With several timers, choose **AND** (all must be met) or **OR** (any one). With no timers, the
minutes in the Curbox requirement apply. Totals can reset at midnight.

### Studying

- 2 seconds of studying starts the timer, and 5 seconds without stops it.
- A phone in view counts as not studying.
- If the camera sees nobody for 5 seconds, the timer waits 30 seconds after you return.
- The book icon above the preview shows whether you are studying. A red, struck-through book
  means you are not.
- **Studying on this device:** tick the screen option in Calibration and calibrate your eyes; looking at the screen then counts.

### Sessions

- **Gestures (optional):** hold a thumbs up or an open palm for a second to start or stop a
  session. A beep confirms it, and time counts only during a session.
- **Away alarm (optional):** if you are gone too long, the app beeps. If you don't come back in
  10 to 30 seconds, everything earned in that session is removed.
- **Screen off (optional):** keeps the camera and timer running while the screen is off.

### Notifications

The study status notification is silent by default. Tap **Notification settings** in the app to
change sound, status bar and lock screen options. What appears on an always-on display depends
on your phone.

### Backup

**Settings → Back up** saves your settings, timers and calibration to a zip file, and **Restore**
loads it. Study time and unlocks are left out. The file holds your stream key, so keep it private.

## Stream to OBS (online version only)

The app serves MJPEG on port 8080, and only when **Stream to OBS** is switched on in Settings.

**USB (most stable)**

1. Run `adb forward tcp:8080 tcp:8080` on the computer.
2. In OBS, add a **Media Source**, turn **Local File** off, and enter `http://localhost:8080`.
3. Set **Input Format** to `mjpeg`.

**Wi-Fi:** switch on **Also allow Wi-Fi** and use the URL the app shows, including its key. The
connection is not encrypted, so use it only on a network you trust.

The **Stream** button also chooses the camera, rotation and flip, and can add or replace the
picture with your device screen.

### Webcam for Discord (Linux, no OBS)

Needs `adb`, `ffmpeg` and `v4l2loopback` (on Fedora, from RPM Fusion).

```sh
sudo modprobe v4l2loopback devices=1 video_nr=10 card_label="FocusCam" exclusive_caps=1
echo v4l2loopback | sudo tee /etc/modules-load.d/v4l2loopback.conf
echo 'options v4l2loopback devices=1 video_nr=10 card_label="FocusCam" exclusive_caps=1' | sudo tee /etc/modprobe.d/v4l2loopback.conf
install -D scripts/pc-webcam.sh ~/.local/bin/pc-webcam.sh
install -D scripts/phone-webcam.service ~/.config/systemd/user/phone-webcam.service
systemctl --user enable --now phone-webcam
```

Pick "FocusCam" in Discord. The stream switch is remembered; open the app once after a reboot.

## Privacy

- Camera frames are analysed on the phone and never saved. They leave the phone only if you
  turn on streaming.
- Calibration stores very low-resolution brightness patterns and face angles, not pictures.
- The offline version has no internet permission.
- The online version can use the network. Google's ML Kit library may send anonymous usage
  metrics to Google.

## Building

Requirements: JDK 17 or newer and Android SDK platform 37.

The eye and gesture models are not in the repository. Before building, download them into
`app/src/main/assets/` using the commands in [the build workflow](.github/workflows/build-apk.yml).

```sh
./gradlew assembleOnlineDebug assembleOfflineDebug
./gradlew testOnlineDebugUnitTest testOfflineDebugUnitTest
```

### Releases

Pushing a tag that starts with `v` runs the workflow. It tests, builds both signed APKs and
attaches them to a release. The tag becomes the version name.

Signing is needed once. Android installs an update only if it is signed with the same key.

```sh
keytool -genkeypair -keystore release.jks -alias tpt -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```

Add the repository secrets `KEYSTORE_B64` (that base64), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
`KEY_PASSWORD`. Keep `release.jks` backed up and never commit it.

## Project layout

```
.github/workflows/build-apk.yml   Tests, builds and releases both versions
scripts/                          Linux webcam helper
app/src/
├── main/       Everything shared: screens, timers, detection, Curbox connection
├── online/     The stream server and network permission
├── offline/    A stand-in with no network code
└── test/       Unit tests for the timer, away alarm and gesture logic
```

## How it talks to Curbox

The app follows [curbox-app/workout-unlock](https://github.com/curbox-app/workout-unlock): the same
AIDL, client, registration and result flow. Each requirement has the ID `tp1.m<minutes>`. When
Curbox launches the check screen, the app confirms the caller is the connected Curbox before it
can return success. Curbox allows 10 minutes on that screen, so build up longer targets first.

## Limitations

- A camera can be fooled, for example by a video. This is a speed bump, not a lock.
- Detection needs decent light and a fixed phone.
- It judges whether you look like you are studying, not what you are learning.

## Credits

- Based on the Curbox unlock example, [workout-unlock](https://github.com/curbox-app/workout-unlock).
- Person detection with an SSD MobileNet model on LiteRT, face detection with ML Kit, eyes and
  gestures with MediaPipe, camera with CameraX.
- The thumbs up icon is from Material Icons, under the Apache License 2.0.
