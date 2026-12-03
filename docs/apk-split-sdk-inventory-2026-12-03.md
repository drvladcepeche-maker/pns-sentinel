# Puzzles & Survival 7.0.301 — APK split and SDK inventory

Target verified on Redmi 10C / Android 13. All five installed split components were SHA-256 checked against the extracted files on the paired Debian ADB host.

## Split components

| Component | Size | Contents / role supported by static evidence |
|---|---:|---|
| `base.apk` | 49,000,987 bytes | Main Android package shell; four DEX files; Kotlin/OkHttp; embedded Google Play Billing, AppsFlyer 6.17.5, Facebook SDK, Firebase components, VK SDK, and AdMob-related strings |
| `split_abPack1.apk` | 486,884,662 bytes | Main Unity content pack: 1,340 AssetBundles, 30 WEM audio files, 18 BNK audio banks, and related metadata |
| `split_config.arm64_v8a.apk` | 38,536,597 bytes | ARM64 native libraries: Unity/IL2CPP, SLua, audio/media, crash and tracing components |
| `split_gpdeku.apk` | 119,049 bytes | Two DEX files containing `com.google.android.play.deku` classes, GameStateManager, and references to `sidekick/current_game_state.json`, virtual display, and isolated split support |
| `split_gpdeku.config.arm64_v8a.apk` | 172,453 bytes | ARM64 native library `libgpdeku.so` for the Deku split |

## Base APK SDK indicators

The DEX string inventory contains:

- Google Play Billing Client classes and purchase-flow APIs.
- AppsFlyer 6.17.5; a corresponding AppsFlyer HTTPS event request was also observed in runtime logs.
- Facebook SDK and Gaming Services classes.
- Firebase Analytics, Database, Installations, Messaging, and Remote Config classes.
- VK API SDK and OkHttp networking classes.
- AdMob-related strings and app-measurement components.

Static presence does not prove that every SDK is active in the current session or identify every endpoint. AppsFlyer is runtime-observed; other SDKs remain static inventory until separately correlated. The Worker must not use billing, purchase, recruitment, or other prohibited flows.

## ARM64 native libraries

| Library | Size | Current interpretation |
|---|---:|---|
| `libil2cpp.so` | 50,650,192 bytes | Unity IL2CPP application code |
| `libunity.so` | 25,175,544 bytes | Unity runtime |
| `libAkUnitySoundEngine.so` | 41,836,840 bytes | Audio engine integration |
| `libslua.so`, `slua.so` | 1,351,776 / 501,080 bytes | SLua runtime bridge |
| `libjndcrash.so` | 879,680 bytes | Crash handling component |
| `libmerit-trace-canary.so` | 395,640 bytes | Tracing/diagnostic component; exact runtime role not yet traced |
| `libRiverSDKNative.so` | 861,808 bytes | Vendor SDK native component; exact role unresolved |
| `libPenInkSDK.so` | 343,912 bytes | Vendor SDK native component; exact role unresolved |
| `libBlueDoveMediaRender.so` | 132,792 bytes | Media/render integration |
| `libtraceroute.so` | 95,976 bytes | Network-related native component; call sites not yet traced |
| `lib_burst_generated.so`, `libdatastore_shared_counter.so`, `libmain.so` | small | Runtime/support libraries; exact role not material to current action map |

## AssetBundle / Lua coverage

The AssetBundle scanner parsed all 1,340 UnityFS bundles in `split_abPack1.apk` with zero parse errors. The scan found 2,001 internal nodes and approximately 1.405 GB of decompressed block data. SerializedFile TextAsset extraction recovered 5,051 XOR-decoded text objects; 5,050 were UTF-8 source-like text. The Lua mapper recovered 342 modules, 4,250 module/command pairs, and 3,779 send call sites. No Lua was executed.

## Runtime attribution limits

- The game package UID is 10321; the Worker package UID is 10337.
- All five split APKs belong to the same Android package and share the game's app identity. Runtime socket metadata cannot identify which individual split emitted a connection.
- A five-sample passive capture showed game-UID connections to `34.107.172.168:443`, `82.23.136.122:8013`, and `65.9.46.117:443`; a Worker-UID connection to `8.6.112.0:443` was also present.
- The Worker API hostname resolved on the paired host to `8.47.69.1` and `8.6.112.1`. The observed Worker-UID peer `8.6.112.0` is not an exact match; do not attribute that socket to Supabase without additional evidence.
- The game foreground activity observed was `com.games37.sdk.AtlasPluginDemoActivity`. This is an activity identity, not proof of the network owner.

The passive observer captures socket metadata only. It does not capture payloads, decrypt TLS, inject traffic, or replay requests.
