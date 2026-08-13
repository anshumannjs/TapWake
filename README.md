# TapWake

Multi-tap screen wake service, built without Android Studio. Requires screen
to be off before the required number of taps is registered; unregisters
itself entirely while the screen is already on, so it costs nothing during
normal use.

## One-time Mac setup (Terminal, no Android Studio)

```bash
# 1. JDK 17
brew install openjdk@17
echo 'export JAVA_HOME=$(/usr/libexec/java_home -v17)' >> ~/.zshrc
source ~/.zshrc

# 2. Android command-line tools + platform tools (adb)
brew install --cask android-commandlinetools
brew install android-platform-tools

# 3. Point ANDROID_HOME at the brew install location, then add to PATH.
# Apple Silicon default path shown; Intel Macs use /usr/local instead of /opt/homebrew.
echo 'export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools' >> ~/.zshrc
echo 'export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools' >> ~/.zshrc
source ~/.zshrc

# 4. Install the SDK platform + build tools this project targets
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
sdkmanager --licenses   # accept all

# 5. Gradle itself (project has no wrapper checked in to keep the download small)
brew install gradle
```

## Point the project at your SDK

Create `local.properties` in the project root (this file is machine-specific,
not checked in):

```
sdk.dir=/opt/homebrew/share/android-commandlinetools
```

(Use whatever `$ANDROID_HOME` resolved to above.)

## Build and install

```bash
cd TapWake
gradle assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Set up Shizuku (needed for both the power button and the tap gesture)

1. Install the Shizuku app (Play Store, or APK from
   https://github.com/RikkaApps/Shizuku/releases).
2. Since the phone isn't rooted, start Shizuku's service via ADB, either:
   - Over USB: `adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh`
     (exact path shown inside the Shizuku app's "Start via ADB" section --
     it varies slightly by Shizuku version, so follow what the app itself
     displays), or
   - Wireless debugging (Android 11+): the Shizuku app has a
     "Start via Wireless debugging" option that pairs directly, no cable
     needed after initial pairing.
3. **This does not persist across reboots** without root -- you'll need to
   re-start Shizuku's service (steps above) each time the phone restarts.
   This is a real limitation of using Shizuku without root, not a bug.
4. Open the TapWake app, tap "Grant Shizuku Permission", and allow it when
   Shizuku prompts.

## Using it

1. Open the "Tap Wake" app on the phone.
2. Confirm the status line reads "Shizuku: permission granted".
3. Try the **Power** button directly first: tap it once (screen should toggle
   like a real power-button press), then press and hold it (the OEM power
   menu with Restart/Power off should appear). This confirms the Shizuku
   command path works before you rely on the tap gesture.
4. Adjust the slider for how many taps you want required (default 2 -- lower
   is snappier but more prone to accidental triggers; raise it if you get
   false positives).
5. Tap "Disable Battery Optimization for this app" and allow it -- otherwise
   Android's Doze mode can delay sensor delivery after the phone's been idle
   a while, making the gesture feel unreliable.
6. Tap "Start Tap-to-Wake".

## A build-verification caveat

This project was written and reasoned through carefully, but it hasn't been
compiled against a real Android SDK/NDK toolchain in the environment this was
built in (no network access to Google's Maven repo from there). The most
likely friction points if something doesn't compile or run as expected:
- The Shizuku `newProcess` reflection call in `ShizukuCommandExecutor.kt` --
  it mirrors Shizuku's own demo app, but library versions do drift. Check
  https://github.com/RikkaApps/Shizuku-API if it fails to resolve.
- Exact Gradle/AGP/Kotlin version compatibility -- if `gradle assembleDebug`
  complains about version mismatches, the versions in `build.gradle` are a
  reasonable late-2025-era baseline but may need a small bump.
Treat the first build as a debugging pass, not a guaranteed one-shot success.

## Tuning detection

If it's missing real taps or triggering on pocket jostling, adjust the
constants at the top of `TapWakeService.kt`:

- `spikeThreshold` -- raise if it triggers too easily, lower if taps aren't
  registering at all.
- `maxTapGapMs` -- how long you have between taps to complete the gesture.
- `cooldownMs` -- how long to ignore sensor input right after a successful
  wake, so the screen turning on doesn't itself get picked up as motion.

After editing, rebuild with `gradle assembleDebug` and reinstall.

## Known limitation

This detects a tap-shaped *shake* of the phone's body via the accelerometer,
not a literal touchscreen tap -- the digitizer is genuinely unpowered while
the screen is off on this device, so a real touchscreen gesture isn't
possible without root + a custom touch driver. In practice this means it
responds to a firm tap or light knock anywhere on the phone, not just the
screen glass.
