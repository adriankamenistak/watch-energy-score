# Watch energy score

Two Wear OS apps for Samsung Galaxy Watch:

- **Energy** (`app`): a 0–100 energy score, similar to Garmin's Body Battery. It uses heart rate and heart rate variability, and comes with a watch face complication and two tiles.
- **Tasks** (`tasks`): Google Tasks on your wrist. Add, finish, schedule and delete tasks.

The score is a hobby estimate, not medical advice.

## What you need

- A Samsung Galaxy Watch with Wear OS 4 or newer
- [Android Studio](https://developer.android.com/studio) with Android SDK 36
- [Git](https://git-scm.com)

There is no ready-made APK, so you build the apps yourself.

## 1. Get the code

```
git clone https://github.com/adriankamenistak/watch-energy-score.git
```

In Android Studio, open the `EnergyScore` folder (not the repo root) and wait for the Gradle sync to finish.

## 2. Connect the watch

1. On the watch, open **Settings → About watch → Software information** and tap **Software version** until developer mode turns on.
2. In **Developer options**, turn on **ADB debugging** and **Wireless debugging**. The watch and PC must be on the same Wi-Fi.
3. Tap **Pair new device** and run these with the addresses and code from the watch. The two ports are different.

```
adb pair WATCH_IP:PAIRING_PORT CODE
adb connect WATCH_IP:PORT
```

`adb` is in the `platform-tools` folder of your Android SDK.

## 3. Install Energy

1. Turn on developer mode for Samsung's sensor service: on the watch, open **Settings → Apps → Health Platform** (called **Health Sensor Service** on some versions) and tap its name about 10 times. Without it, the app can't read heart rate variability and uses heart rate only.
2. In Android Studio, pick the `app` configuration and your watch, then press **Run**.
3. Open **Energy** on the watch and allow the sensors, set to **All the time**.
4. Add the **Energy score** complication to your watch face, or add an **Energy** tile.

The score starts at 50 and learns your resting heart rate over time, so the first days are less accurate.

## 4. Install Tasks (optional)

Tasks needs your own Google sign-in keys.

1. In [Google Cloud Console](https://console.cloud.google.com), create a project and enable the **Google Tasks API**.
2. Set up the OAuth consent screen and add yourself as a test user.
3. Create an OAuth client of type **Web application** with this redirect URI: `https://wear.googleapis.com/3p_auth/com.adrian.watchtasks`
4. Add the keys to `EnergyScore/local.properties`. Git ignores this file, so never commit the keys elsewhere.

   ```
   tasks.clientId=YOUR_CLIENT_ID
   tasks.clientSecret=YOUR_CLIENT_SECRET
   ```

5. Pick the `tasks` configuration and press **Run**. Open **Tasks** on the watch and finish the sign-in on your phone.

## Build from the command line

Run this in `EnergyScore`. It needs JDK 17 or newer (Android Studio includes one) and the SDK path in `local.properties` or `ANDROID_HOME`.

```
./gradlew :model:test :tasks:testDebugUnitTest
./gradlew :app:assembleDebug :tasks:assembleDebug
```

On Windows PowerShell, use `.\gradlew.bat`. The APKs land in `app/build/outputs/apk/debug` and `tasks/build/outputs/apk/debug`.
