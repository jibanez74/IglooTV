# Igloo TV

Igloo TV is a Kotlin and Jetpack Compose app for Android TV, Google TV, and Fire TV. Use your
remote's D-pad to browse your library, search for something to watch, and pick up where you left
off on your self-hosted [Igloo media server](https://github.com/jibanez74/Igloo).

**Igloo TV is in pre-production.**

## Build and run

### Prerequisites

- Git and JDK 17. Use JDK 17 for both Android Studio and command-line builds.
  [Android Gradle Plugin compatibility](https://developer.android.com/build/releases/agp-9-5-0-release-notes#compatibility)
- Android SDK Platform 37.1 (`sdkmanager "platforms;android-37.1"`), SDK Build-Tools, and
  Platform-Tools (`adb`). The app targets API 37.
- A TV target running API 28 or later. Use an Android TV or Google TV device, a compatible Fire TV
  device, or a TV emulator. For an emulator, install Android Emulator and a TV system image.
- A running Igloo server reachable from the TV and an account on that server. The server needs
  [Igloo #494](https://github.com/jibanez74/Igloo/pull/494) (December 24, 2026) or later: with an older one, the Tracks
  tab and Play all stop after 50 tracks.

The [version catalog](gradle/libs.versions.toml) pins the Android Gradle Plugin and dependencies.
The [Gradle wrapper configuration](gradle/wrapper/gradle-wrapper.properties) pins Gradle.

Clone the repository and enter its root directory.

```bash
git clone https://github.com/jibanez74/IglooTV.git
cd IglooTV
```

### Android Studio

1. Open the `IglooTV` directory in Android Studio. Use a release that supports the project's Android
   Gradle Plugin.
2. Install the SDK components in **SDK Manager**, select JDK 17 as the **Gradle JDK**, and let
   Gradle sync finish.
3. Create and start a TV emulator in **Device Manager**, or enable debugging on your physical TV
   and connect it with `adb`. Accept the debugging authorization prompt if one appears.
4. Select the **app** run configuration and your TV target, then click **Run**.

### Command line

From the repository root, point `JAVA_HOME` at JDK 17 and add the SDK's `platform-tools` directory
to `PATH`. If Android Studio hasn't set `sdk.dir` in `local.properties`, set `ANDROID_HOME` to your
SDK directory. Start your TV emulator or connect your TV with debugging enabled.

```bash
adb devices
```

Copy the serial of your TV target from the row marked `device` and replace `emulator-5554` below.

```bash
serial=emulator-5554
./gradlew :app:assembleDebug &&
  adb -s "$serial" install -r -t app/build/outputs/apk/debug/app-debug.apk &&
  adb -s "$serial" shell am start -n com.igloo.blindpenguincoder/.MainActivity
```

The `-r` flag keeps the app's local data when updating an existing install. These examples use
Bash. For Gradle commands in Windows Command Prompt, use `gradlew.bat` in place of `./gradlew`.

Once the app opens, [connect and sign in](#connect-and-sign-in).

### Unit tests and lint

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

### Connected tests

Use a disposable Google TV API 34 emulator for the full suite. Tests can replace profiles and
settings. Check `adb devices -l` and set `serial` to that emulator's serial in Bash.
Use `ANDROID_SERIAL` to select the emulator for each run and keep the app installed.

```bash
ANDROID_SERIAL="${serial:?Set the target serial}" ./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

After the run, even if assertions fail, remove only the instrumentation package. If installation
failed because of a signing conflict, leave both packages in place.

```bash
adb -s "${serial:?Set the target serial}" uninstall com.igloo.blindpenguincoder.test
```

## Connect and sign in

1. Choose **Get started** and enter your **Server address**, including `http://` or `https://` and
   the port if needed. Choose **Connect** to check and save the address.

   - On a **TV emulator**, use `10.0.2.2` for a server on the development computer, for example
     `http://10.0.2.2:8080` if the server listens on port 8080.
   - On a **physical TV**, use a LAN IP address or hostname the TV can reach, with your server's port.

2. On Android 17 (API 37) and later, allow **Nearby devices** when prompted for access to a server
   on your local network. [Android 17 local network permission](https://developer.android.com/about/versions/17/behavior-changes-17#local-network-protection-permission)
3. To sign in with **Quick Connect**, scan the QR code or open the displayed address in a browser.
   Sign in if prompted, then enter the six-character TV code under **Quick Connect** in Igloo's
   **Account** settings. Choose **Continue**, then **Approve device**. If the emulator displays a
   `10.0.2.2` address, open `/settings/account` using the server address reachable from your browser,
   such as `http://localhost:8080/settings/account` on the development computer.

   To sign in directly on the TV, choose **Use email & password instead**.

4. Enter your profile PIN if prompted.

### Troubleshooting

- **Gradle can't find or use Java.** Check that the IDE's **Gradle JDK** or the terminal's `JAVA_HOME`
  points to JDK 17.
- **SDK or platform missing.** Check the SDK path in `local.properties` or `ANDROID_HOME`, then
  confirm SDK Platform 37.1 and the requested Build-Tools are installed there.
- **TV missing or unauthorized in `adb devices`.** Start the TV emulator or enable debugging on the
  physical TV, connect it, and accept the device authorization prompt.
- **Target is incompatible.** Check that it runs API 28 or later and reports
  `android.software.leanback`. Use a TV system image when creating an emulator.
- **Local network permission denied.** Choose **Retry** to request permission again, or
  **Open Settings** to allow **Nearby devices** and then return to Igloo TV.
- **Server check or sign-in can't reach Igloo.** Check the scheme and port, confirm the server is
  running and listening on a reachable address, and check firewall and DNS settings. For HTTPS,
  use a certificate trusted by the TV.
- **Quick Connect code expired.** Choose **Try again** on the TV and approve the new code.

## What works today

- Browse movies, shows, albums, musicians, and tracks. Search the library from the TV.
- Play movies and episodes with saved watch progress. Resume from **Continue Watching** on Home.
  Video supports Direct and HLS playback with audio and subtitle selection. Media3 handles playback
  on the TV, and the Igloo server handles transcoding and remuxing.
- Play and shuffle music from an album, a musician's page, or the track library.
- Create a movie watch room with **Watch Together** or join a room you're invited to. Room owners
  can edit invitees, and invitees can leave.
- Save and switch between household profiles, including PIN-protected profiles. Signing out
  removes the selected profile and keeps the others and the server address.

**Current limitations.** Settings is a placeholder. Playback for TV show extras is pending.
Playlists, music play-stat reporting, and background music playback are unfinished.
[Known TalkBack navigation gaps](https://github.com/jibanez74/IglooTV/issues/50)

## Project links

- [Design system](docs/design-system.md)
- [Known issues](https://github.com/jibanez74/IglooTV/issues). Server problems belong in the
  [Igloo repository](https://github.com/jibanez74/Igloo/issues).

## License

Copyright (C) 2026 Jose Ibañez. Licensed under `GPL-3.0-or-later`.

Igloo TV is free software. You can redistribute it, modify it, or both under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of
the License or, at your option, any later version.

Igloo TV is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY, including
the implied warranties of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
[GNU General Public License](LICENSE) for more details.

Third-party libraries bundled in the app and their licenses are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
