# FENRIR Android Agent

FENRIR is a personal fork of [OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse), retaining its Android phone-agent foundations while introducing a FENRIR identity and selectable assistant personas.

## Included in this fork

- App-facing name changed to **FENRIR**.
- Selectable prompt personas in Settings → AI → Personality mode:
  - Normal
  - Jarvis
  - Ultron
  - Dark Fenrir
  - Tactical
- Selected persona is persisted in Android DataStore and injected into each agent run.
- A regression test verifies that Dark Fenrir is used instead of the old Dark Mortex name.
- Original OpenPhoneUse Android accessibility, model-provider, memory, and confirmation-policy implementation is retained.

## Safety boundary

Personality modes change communication style only. They do not grant additional Android permissions, bypass the app's confirmation policy, or override Android's Accessibility settings. Sensitive actions remain subject to the original application-side gates.

## Build

Open this directory in Android Studio and let Gradle sync. The project uses the Gradle wrapper. A debug APK can be built with:

```bash
./gradlew :app:assembleDebug
```

The build and unit tests were **not verified in this environment** because the Gradle distribution could not be downloaded (network DNS unavailable). Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` in an environment with Android SDK and Gradle distribution access.

## Package identity

The Android namespace and application ID remain `com.phoneuse` to avoid breaking upstream integrations and deep links in this initial fork. The launcher/app label is FENRIR. Change the application ID only as a separately tested migration.

## License

The upstream project is MIT-licensed. The original `LICENSE` file is retained; see it for the required copyright and permission notice.
