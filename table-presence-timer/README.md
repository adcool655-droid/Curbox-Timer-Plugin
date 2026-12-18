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
