# Handmic

Hold the mic button on your phone, speak, and your voice plays live on a connected Bluetooth speaker.

Native Android (Kotlin, no third-party libraries). Min Android 8.0 (API 26).

## Get the APK

**Option A: GitHub Actions (no setup on your PC)**

1. Create a new GitHub repo and push this folder to the `main` branch.
2. Open the repo's **Actions** tab. The *Build APK* workflow runs on every push (or press *Run workflow*).
3. When it finishes, open the run and download the **handmic-apk** artifact. Unzip it to get `app-debug.apk`.
4. Copy the APK to your phone and install it (allow "install unknown apps" when asked).

**Option B: Android Studio**

Open this folder, let Gradle sync, then *Build > Build APK(s)*.

## Use it

1. Pair the Bluetooth speaker with the phone and connect it.
2. Open Handmic and allow the microphone.
3. Hold the button and speak. Release to stop.
   To talk hands-free, keep holding and slide your finger up into the lock pill. The mic stays on until you tap the button once.
4. Use the **Boost** switch (1x, 2x, 3x) if the phone mic sounds quiet. Speaker loudness follows the phone's media volume.

## Things to know

- Bluetooth speakers add their own delay, usually 150 to 300 ms. The app keeps the Bluetooth stream awake so the first word is not clipped, but the delay itself comes from the speaker link and cannot be removed in software.
- If the phone is close to the speaker, the mic will pick the speaker up and squeal. Keep some distance or lower the volume.
- The app uses the phone's built-in mic and sends audio to the speaker as normal media (A2DP), so the speaker's own mic is not used.
- Keep the app open on screen while using it. It stops when it goes to the background, and the screen stays awake while it is open.

## Layout

```
app/src/main/java/com/suchock/handmic/
  MainActivity.kt   screen, permissions, speaker detection, hold-to-talk
  AudioEngine.kt    AudioRecord to AudioTrack streaming thread
  MicButtonView.kt  custom button with level-reactive rings
  Palette.kt        colors and small UI helpers
.github/workflows/build-apk.yml   cloud build
```
