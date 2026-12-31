# Live native mesh 0.13

This version preserves the user-owned node store and Android radio protocol
while moving the nearby peer lifecycle into the native Freenet Rust executable.

```mermaid
flowchart LR
    A[Android Wi-Fi Direct] --> B[Signed radio round trip]
    B --> C[Bounded app-private atomic route file]
    C --> D[One live Rust Freenet transport manager]
    W[Allowed public bootstrap] --> D
    D --> E[Local contract API and persistent store]
```

- A cold offline phone starts its native listener while discovery runs, even
  before a neighbor appears. Signed control exchanges renew each peer's
  freshness; missing control exchanges and group teardown retire routes. The
  route file contains only addresses, UDP ports, transport public keys and a
  monotonic revision. The file is committed with Android `AtomicFile`; the
  core independently validates it and expires unrenewed snapshots.
- Local peers do not change launch arguments or restart the native process.
  The core's wildcard network socket survives newly created P2P interfaces.
  Private neighbors are not added to the public seed list or advertised as
  gateways. The existing node identity and app-private data remain in place.
- Actual changes to the permitted Internet interface retain the separate
  existing safety policy: a controlled restart may still be needed to remove
  forbidden WAN sockets or install newly authorized public bootstrap seeds.
  Mesh disconnect/rejoin alone must not do so. Battery, thermal, network
  data policy, user stop, and crash recovery remain authoritative.
- No root, VPN, external forwarding, contact/photo/SMS access, or new Android
  permission. The local client API remains bound to loopback.

## Build and verification

The experimental Rust core is maintained separately from stock Freenet,
against upstream v1.0.2. Local native Docker tests verify two bridged private
networks, fresh contract retrieval, selective mesh removal/rejoin, identical
upstream connection ID and process marker, and preservation of a saved
gateway cache during the seedless offline start. These are not radio
performance measurements.

Use the upstream-pinned NDK 28.2.13676358 (r28c), Rust 1.100.1, ARM64 and
Android API 28. Package the resulting **executable** (not a JNI library) as
`app/src/main/jniLibs/arm64-v8a/libfreenet.so`. Verify its ELF architecture,
16 KiB LOAD alignment, interpreter, and SHA-256 before packaging. Gradle's
explicit opt-in `-PprebuiltNode=true -PliveMeshCore=true -Pabis=arm64-v8a
-PliveCoreSha256=<verified executable SHA-256>` verifies the actual artifact
instead of silently substituting a stock binary. Use a distinct app version
for the candidate.

Verify that the installed app launches the native child and its local
dashboard before testing Wi-Fi Direct. Then disconnect/rejoin only the
offline phone while the online phone's WAN remains unchanged; test fresh
contract retrieval and separately measure actual performance, screen lock,
battery and range. A successful APK build is not a physical test pass.

## Local candidate record (December 31, 2026)

- Core: `8b296fa6f89234705eac0fc56aedfd3fa5af20ee` (upstream v1.0.2 plus live routes).
- Core executable SHA-256: `d8766e40607a3c3cb4bd25fe2487014def812ba33ddee4d03197f5d5a80a16dc`.
- ARM64 ELF64 PIE, `/system/bin/linker64`, 16 KiB alignment on every LOAD segment.
- APK: `FreenetMeshNative13.apk`, version code 13, `0.13-native-live-routes`, ARM64.
- APK SHA-256: `0abfb64bd957f061ead308f4b9751ec486dafa131aca005f13287d140eb0e1bb`.
- 140/140 Android unit tests, package alignment and v2 signature verified;
  packaged core hash matched the original executable. Signing certificate
  matches 0.12 and its original APK checksum remains unchanged.
- Initial two-phone testing confirmed Samsung offline cold start, a live
  authenticated Wi-Fi Direct peer, and recovery after failed association.
  The tester reported fast, working browsing. Further physical continuity,
  range, battery and multi-peer testing remains in progress.
