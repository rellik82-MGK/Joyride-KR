# Joyride KR for Android

**English** · [한국어](README.ko.md)

**[Download Joyride 0.1.56 for Android (APK)](https://github.com/rellik82-MGK/Joyride-KR/releases/download/v0.1.56/Joyride-0.1.56-release.apk)** · [Release notes](https://github.com/rellik82-MGK/Joyride-KR/releases/tag/v0.1.56) · [SHA-256](https://github.com/rellik82-MGK/Joyride-KR/releases/download/v0.1.56/Joyride-0.1.56-release.apk.sha256)

Open the downloaded APK on your Android phone and tap **Install** or **Update**. If prompted, allow installation from the browser or file manager you used. Android requires the same signing certificate to update an existing app. A build from another distributor may have a different signature. Uninstalling it clears its local data.

**Speak a command, then let Joyride work with the microphone off.** Google speech recognition turns your words into text. Joyride sends the command and your shared screen to Skydive so it can navigate Android apps.

Version **0.1.56** · Android 13 or later · 32-bit and 64-bit ARM · Signed APK and source code

This is an unofficial modification of [fundotinc/joyride](https://github.com/fundotinc/joyride/tree/a4afc71f01ec98d5f09ac5f3c7927a62e9ee77b6). It is maintained independently of the original developers and OpenAI.

## Why use dictation?

Try saying “Find the screen timeout setting.” Once you finish speaking, the microphone can turn off while Joyride looks through Settings.

1. **Speak once.** Tap **Start** or use the digital assistant shortcut. Google transcribes your command in Korean or English.
2. **Let Joyride work.** Joyride submits the transcript automatically. It shares your screen with Skydive without streaming microphone audio to it.
3. **Speak again when needed.** Start another dictation for a follow-up. Once connected, Joyride ends sharing and closes its task after eight seconds without commands or actions. The timer pauses while you compose a command.

The goal is to save audio tokens during a task. Processing text and analyzing the screen can still count toward usage. Savings vary by task and have not been measured.

## Getting started

1. Install the APK above or build from source. Choose **Sign in with ChatGPT** with an account that has [Skydive access](https://openai.com/index/meet-skydive/).
2. Choose **Enable app access** and turn on **Joyride Controls** in Android Accessibility settings. On Galaxy devices, look under **Accessibility → Installed apps**.
3. Open **⋯ → Language** and choose **English** or **한국어**. In Korean, use **⋯ → 언어 → English**. The choice applies to the interface and Google dictation and persists across launches. Android’s app language settings are also available before sign-in.
4. Tap **Start**, grant microphone access, and speak one command. For text input, choose **⋯ → Type a command**, enter your request, then tap **Run**.
5. Review Android’s screen sharing prompt before approving it. Return to Joyride and tap **Stop** to end control at any time.

### Shortcuts and follow-up commands

- Choose **⋯ → Default assistant**, select Joyride, then assign the digital assistant to a long press of the side button in device settings. Availability depends on the phone.
- The compact listening bar waits about two seconds after a pause. Dictation inside the app waits about five seconds. Timing depends on the speech events reported by Google. Dictation times out after eight seconds without initial speech or 60 seconds overall.
- During a session, invoke the assistant again or use **⋯ → Dictate next command** to continue sharing the same screen.

### Accounts and usage

Open **⋯ → Manage accounts** when no task is running. **Add account** opens browser sign-in. Use **Switch** to select a saved account or workspace, **Refresh** to update usage, or **Sign out** to remove a session from this device.

The account screen shows the email address, plan, and available Codex usage percentages and reset times. These limits include activity outside Joyride. Access and usage information depend on the service and may change.

## Why can a visible button fail to respond?

In one Google Play Store test, **Manage apps & device** was visible in the profile menu, but Android’s accessibility service could not find the individual controls inside the popup. Even a correctly positioned pointer may fail in this situation.

- Apps can [restrict accessibility interactions with sensitive controls](https://developer.android.com/reference/android/view/View#ACCESSIBILITY_DATA_SENSITIVE_YES). We could not confirm whether this caused the Play Store behavior.
- A popup may take time to expose its controls. A keyboard or another window may also cover a button. Joyride checks for an accessible button first and can fall back to a coordinate tap if no matching button is found and the target is safe.
- Android can deliver a gesture without the app responding. Slow transitions and reaching the end of a list can also leave the screen unchanged.

**Orange circle** — If the same target remains and Joyride detects no response about 1.2 seconds after a delivered tap, it may ask for help. Check whether the action already happened before tapping the indicated spot yourself.

**Orange arrow** — If repeated swipes in the same direction leave the screen nearly unchanged, swipe in the direction shown. Joyride tries to continue once the page moves and settles.

## Permissions and privacy

- Google speech recognition may use the network. Review your device’s speech settings before dictating sensitive information.
- Joyride sends command text and shared screen content to OpenAI. Avoid sharing sensitive screens.
- Accessibility access lets Joyride tap, swipe, and edit text. Check important actions such as payments, deletions, and sending messages yourself.
- Saved sessions are encrypted on the device using Android Keystore. Signing out of Joyride may leave your browser signed in.

## Build and test

Use JDK 21 or later, Android SDK 37, Build Tools 37.0.0 or 36.0.0, and Node.js 24 or later. Set `JAVA_HOME` and `ANDROID_HOME`.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest
node --test tests/*.test.mjs
```

The debug package is `inc.fun.joyride.debug`. The release package is `inc.fun.joyride`. Android requires a matching signing identity to update an existing installation.

For a release build, keep your own keystore outside the repository. Set `SKYDROID_STORE` to its absolute path and `SKYDROID_ALIAS` to the key alias (default `release`). Provide `SKYDROID_PASSWORD` through a secret manager. The script expects the same password for the key and keystore. Run `./scripts/release.sh`. No private signing material is included.

## License

[MIT License](LICENSE) · Copyright (c) 2026 Thomas Dimson and contributors. See the [original project](https://github.com/fundotinc/joyride).
