# Amphora runtime bridge

DirectGames can download and stage the official Amphora Android ARM64 runtime without converting it into a WineDirect/Proton component.

## What this adds

- A new **Amphora** page in the launcher.
- Reads the runtime pin from the Amphora recipe in `bandicox/amphora`.
- Downloads the immutable `.tar.xz` artifact only when requested.
- Checks the expected archive size and SHA-256 before extraction.
- Uses DirectGames' existing tar.xz extractor, including its path and symlink safety checks.
- Validates the runtime manifest, target ABI, Android API floor, Wine loader/server, FEX modules and Vulkan Wrapper.
- Keeps the compressed archive in `files/amphora/archives` and the extracted runtime in `files/amphora/runtimes`.
- Leaves DirectGames' existing Wine/Proton components, prefixes and game configuration untouched.

The recipe is intentionally resolved at install time, so the launcher follows the current immutable runtime name and checksum rather than shipping a stale archive in the APK.

## Why it is not a selectable Wine component yet

Amphora is an Android runtime SDK, not a standalone Wine directory compatible with DirectGames' WineDirect display injection. Its host owns process/session startup and the game surface through Amphora SDK services. DirectGames currently starts Wine itself and expects its own WineDirect display bridge, environment variables and process monitoring.

Consequently this change **only installs and stages** Amphora in an isolated directory. It does not route games through Amphora, and it does not advertise Amphora as a Proton option. Doing that safely requires a second integration: embed the Amphora SDK/host contract, connect its session lifecycle to DirectGames' library and game UI, and validate its Vulkan Wrapper and presentation path on target Mali hardware.

## Device requirements and validation

- Android API 31+.
- `arm64-v8a`.
- Runtime archive must match the Amphora recipe's SHA-256 and byte count.
- Android 14 meets the SDK floor. Mali G57 runtime performance is not certified by this packaging test; a real device run is still required.
