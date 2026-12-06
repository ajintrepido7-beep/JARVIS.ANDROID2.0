# JARVIS Android

An early Android voice-assistant prototype with:
- Compose-based interface
- Speech-to-text and text-to-speech
- Anthropic API connection
- Local conversation-note backup
- Optional GitHub Gist memory sync

## Build

GitHub Actions builds a debug APK whenever code is pushed to `main`, or when manually started from the Actions tab. Open the latest successful workflow run and download the `JARVIS-debug-APK` artifact.

## Important limitations

- This is a prototype and has not yet been tested on a physical TECNO Spark Go 3.
- Wake phrase listening is experimental and only works while the app is open; it is not an always-on background hotword service.
- AI responses require internet and a valid Anthropic API key. This is not an offline AI assistant.
- Phone-control actions (placing calls, sending SMS, alarms, flashlight, opening apps) are not implemented in this first build.
- API credentials are stored in app preferences in this prototype. Do not share the device or repository with anyone who should not access them. A production release should use Android Keystore and a safer backend design.
- Local memory is a rolling text log, not a structured or intelligent personal memory system.
