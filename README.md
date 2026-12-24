# عدّاد الصلاة — Salah Counter

Offline Android app that counts ركعات and سجدات by touch or by the proximity
sensor, announces التشهد, and tells you which prayer you just finished.

## Getting the APK without installing Android Studio

1. Push to `main`. The **Build APK** workflow in the **Actions** tab starts on
   its own (or run it manually with *Run workflow*).
2. When it turns green — about 4–6 minutes — open the run and download the
   **salah-counter-apk** artifact. Unzip it to get `app-debug.apk`.
3. Copy the APK to your phone, tap it, and allow "install unknown apps" for
   whichever app you opened it from.

Every build is signed with the same key, so a new APK installs over the old
one and keeps your settings and log. The key is not in the repo: CI restores it
from two repository secrets (Settings › Secrets and variables › Actions):

- `SIGNING_KEYSTORE_BASE64`: the PKCS12 keystore, base64-encoded, key alias `salah`
- `SIGNING_PASSWORD`: its password

Without them the build stops with an error rather than producing an APK that
can't update the installed app. The key is fine for your own phone; Google Play
needs its own upload key.

## Settings (الإعدادات)

Open them from the sliders icon at the top of the prayer list.

- **طريقة العدّ**: count each sujood by touching the screen, or with the
  proximity sensor. For the sensor, lay the phone face-up on the prayer mat
  where you prostrate; it counts when your head comes near the top of the phone,
  where the sensor sits. As in a phone call, the screen goes dark while your
  head is over it and lights up again when you rise. Taps on the screen don't
  count in this mode.
- **مسافة التفعيل**: how close counts as "near", in cm. The slider shows the
  sensor's live reading as a marker, and the line under it counts every time
  something came near, so you can test it with your hand (the screen goes dark
  while your hand covers the sensor; the count is what you see afterwards). Most
  phones only report near/far at a distance fixed in hardware; the app notices
  this and says so, because on those phones the slider has no effect.
- **اقلب الشاشة**: draws the counter upside down, for when the phone lies with
  its top toward you so the sensor is under your head.
- **نغمة عند التشهد**: soft bell notes as the word تشهد appears, on by
  default: two rising for the middle tashahhud (and every one in لامحدود), three
  falling for the final one, which is the only one in الفجر. They play at the phone's media volume, so silent mode doesn't mute
  them; turn the switch off for the masjid. تراجع or leaving the prayer cuts
  them short. The sound is synthesised in `www/index.html`, no audio file.
- **حجم العناصر**: 80% to 150%, applied to every screen.

The proximity sensor only exists in the APK. Opened in a browser, the option
is disabled with a note.

### How sensor counting avoids false counts

- Nothing counts for the first 10 s of a prayer (or of a restored one), while
  you put the phone down.
- The sensor must read "far" for 0.6 s before the next "near" counts, so a
  flicker during one sujood isn't counted twice. The 1.5 s cooldown between
  counts still applies.
- Nothing counts while تشهد is on screen.
- If the sensor sends nothing at all in the first 3 s of a prayer, the counter
  says so and counts by touch for that prayer instead.
- If a button is pressed within 4 s of a sensor count, that count was your hand
  reaching for the phone, not your head, and it's taken back (with a short
  note on screen). This is what keeps "إنهاء الصلاة" on an open prayer from
  adding a sujood when you pick the phone up.

## Prayer day and unfinished counts

- The prayer day turns over at 4 am, so a late العشاء still marks the evening it
  belongs to; finishing الفجر after midnight starts the new day early.
- The count in progress is saved after every sujood. If the app is closed and
  reopened within 30 minutes, it comes back where it was.

## Changing the app

Everything on screen lives in `www/index.html`, one file with no build step.
Edit it, push, and the workflow produces a new APK. The version Android shows
comes from `version` in `package.json`; `versionCode` is the CI run number, so
every build installs as an update.

## Building locally instead (needs the Android SDK)

```bash
npm install
npm run android:init    # generates the android/ folder and applies native tweaks
npm run android:apk     # android/app/build/outputs/apk/debug/app-debug.apk
```

Put the keystore at `signing/salah.keystore` and set `SIGNING_PASSWORD` to sign
with the shared key; without it the build uses a throwaway debug key, and that
APK won't install over one from CI. These scripts assume a Unix shell (`python3`,
`./gradlew`). On Windows, run the steps of `android:init` one by one with `py`
instead of `python3`, then `gradlew.bat assembleDebug` inside `android\`.

## What the native patches do

`patch-android.py` runs after the Android project is generated and:

- registers the proximity sensor plugin (`native/ProximityPlugin.java`). Some
  phones (a Galaxy Note 20 Ultra, for one) give ordinary apps a single cached
  reading and never power the sensor. The plugin therefore uses the route phone
  calls use, a proximity screen-off wake lock, listens on every proximity sensor
  the phone lists, and also treats the screen going dark while the phone stays
  awake as "near". Settings shows what it found under the sensor options.
- adds the `WAKE_LOCK` permission that route needs
- keeps the screen awake while the app is open, so it never sleeps mid-prayer
  and swallows touches
- adds the `VIBRATE` permission, so each count gives a short buzz
- locks the app to portrait (Android ignores this on tablets and unfolded
  foldables)
- sets `versionName` from `package.json` and `versionCode` from the CI run
- signs with `signing/salah.keystore` when it's there

The Android back gesture is handled in `www/index.html` through the App plugin:
it closes Settings, needs a second press to leave a prayer in progress (like
خروج), goes home from the finish screen, and exits from the prayer list.

## Keeping the screen on

In the APK this is settled natively by `FLAG_KEEP_SCREEN_ON`, and nothing can
override it. Opened as a plain web page the app has to fall back on two weaker
layers, both in `www/index.html`:

1. the Wake Lock API, which needs a secure context and so is missing on
   `file://`;
2. a muted 64×64 looping video, which Android will not sleep the screen during.

The video is why the page carries two small `data:video` blobs. Inside the APK
the page removes it, since the native flag already does the job.

## Files

```
www/index.html               the whole app
www/fonts/                   Amiri + Tajawal, bundled so it works with no internet
native/ProximityPlugin.java  proximity sensor → "change" events with the raw distance
assets/                      source icon and splash art (1024px / 2732px)
make_icons.py                regenerates assets/ if you want to change the artwork
patch-android.py             native tweaks, applied after `cap add android`
capacitor.config.json        app id and name
signing/                     (not committed) the keystore, written by CI from secrets
```
