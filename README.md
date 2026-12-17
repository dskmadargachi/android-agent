# Android Agent — Digital Seva Kendra (rajeshshop.in)
Native Android agent: Live Queue, WiFi/USB print, Counter, Passport sheet with
background removal, WhatsApp bot (embedded Node + Baileys, default OFF — PC primary),
PDF signature verify, Gemini help, Wi-Fi Share with the shop PC, and Customer
Receive (QR upload page on the shop Wi-Fi, port 47833; the LAN URL is also sent
as `wifi_send` in the presence heartbeat). Owner interface English, cream/orange.
## Update
Settings -> Check for Update downloads the latest APK from GitHub Releases and installs
it in place (WhatsApp login and keys are kept).
## Build
Push to `main` -> GitHub Actions builds the APK and publishes a Release `v<version.txt>`.
Binaries (libnode.so, Baileys bundle, TFLite, model) are fetched in CI by
`ci/fetch-binaries.sh`; they are not committed. Signing uses GitHub Secrets
`ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASS`, `KEY_ALIAS`, `KEY_PASS` — the keystore
is never in this public repo. Bump `version.txt` + `version-code.txt` for a release.
Local build: `KEYSTORE_PASS=... bash build.sh`
