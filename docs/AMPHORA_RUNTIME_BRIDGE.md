# Amphora runtime bridge

DirectGames embeds the public Amphora Android SDK as a separate Windows-game host. Amphora is not converted into a WineDirect/Proton component.

## Integration

- CI builds the public Amphora SDK (build.amphora:amphora-sdk:0.3.0) from a pinned upstream source revision and publishes the SDK, UI and Rust-backed core AARs to a local Maven repository for DirectGames.
- The Amphora Engine page installs and verifies the SDK-pinned Android ARM64 runtime through AmphoraSdk.runtime.
- If an earlier DirectGames build downloaded the matching SHA-256-verified runtime archive, the page stages it in Amphora's supported sideload location. The SDK then performs its own verification and transactional installation.
- Local Windows EXE games can be launched through AmphoraSdk.library and AmphoraSdk.sessions. The SDK owns the Wine process, the dedicated :wine process, game surface, session lifecycle and per-game prefixes.
- Store-managed games, Android ports, macOS entries and non-EXE entries continue using their existing DirectGames launch routes.

## Isolation and compatibility

Amphora maintains its own game library, settings, Wine prefixes, session host and graphics path. It does not reuse DirectGames' existing prefixes, store sign-ins, WineDirect display/input controls or per-game WineDirect settings. The launch paths remain separate so selecting Amphora cannot corrupt or reinterpret an existing DirectGames prefix.

The Amphora :wine process is excluded from DirectGames' store and launcher initialization. The SDK manifest contributes its private SessionActivity, SessionService, session warmup and log provider.

## Build and device validation

- Android API 31+ and arm64-v8a are required; the app compiles against Android API 37.
- The SDK is built from a pinned Amphora source revision in a dedicated CI job using its pinned Rust and Android NDK toolchain. The resulting AAR publications are consumed locally by the DirectGames build and unit tests.
- CI validates packaging and code integration. It does not certify rendering or performance on Helio G100 / Mali-G57; an actual device launch and sustained-play test is still required.
