# Live native mesh 0.20

This version preserves the native Freenet store, contract API and identity while extending the existing Wi-Fi Direct transport with an optional local-only router link.

```mermaid
flowchart LR
    A[Android Wi-Fi Direct discovery] --> B[Authenticated signed control exchange]
    R[Managed Wi-Fi station callback] --> B
    B --> C[Atomic app-private route snapshot]
    C --> D[Native route catalog]
    D --> E[Scoped UDP socket for managed Wi-Fi]
    D --> F[Ordinary UDP socket for direct / WAN]
    E --> G[One Freenet transport manager]
    F --> G
    G --> H[Local contract API and persistent store]
```

- Cold offline nodes start their listener while discovery runs. Verified endpoint/key pairs carry monotonic revisions and expire without renewed control exchanges. The `fmesh2` snapshot supplies the exact OS network handle only for an app-owned managed station route; `fmesh1` remains compatible.
- The Android adapter selects a distinct station UDP port. The Rust core uses `android_setsocknetwork` on a socket for the exact verified endpoint; it verifies the selected source address and rejects unavailable or retired routes. Wi-Fi Direct and WAN traffic retain the ordinary socket. No blanket private-address whitelist or shared default-route override.
- Android uses `WifiNetworkSpecifier` with user consent for local-only Wi-Fi, and serializes initial station association and Wi-Fi Direct discovery. The Windows adapter holds the admitted Wi-Fi Direct device reference for the life of the link.
- A radio topology change alone should not require a native process restart. A real change of permitted WAN may still require a controlled restart to enforce network policy or restore bootstrap seeds. Do not mistake an authenticated control route for an established native connection.
- The client API stays loopback-only. No system-wide VPN, root access, arbitrary forwarding or access to contacts, SMS or photos is required. The project does not provide general Internet sharing.

## Build and source verification

Upstream Freenet core v1.0.2, Rust 1.100.1, Android NDK r28c (28.2.13676358), API 28 and ARM64. See [complete shared source patch](../core-patches/README.md) and the root README. Package the native executable, not a JNI library, as `android/app/src/main/jniLibs/arm64-v8a/libfreenet.so` and verify its actual SHA-256 in Gradle. Windows uses a separate radio/control adapter, built with the Windows SDK; its core is compiled from the same source family.

## Verified development candidate (December 31, 2026)

- Android source revision `41a6ed40ec917bfea2292c5b71f49b2f39e9e86a`.
- Native core source revision `e967ef4512876f23df974507ed70d5d3680c8462`, based on upstream v1.0.2. Tested ARM64 executable SHA-256 `46a173dacc2b33679a42d31d6e53e5af672f6dd232fc93c8f6da36fc234bc996`.
- APK `FreenetMeshRouter20.apk`, version code 20, `0.20-native-scoped-router`; SHA-256 `5f4e946c6ec5c0273e87a83533bc5c0fa175f08758f123ca8d01b0d65993606a`. 152 Android unit tests passed, verified v2 APK signature and 16 KiB ELF and APK alignment. These hashes identify the local test artifacts; they are not public release downloads.
- Native: nine route catalog cases, two scoped UDP loopback tests, Windows compile-check and ARM64 cross-compilation. The earlier three-node Linux simulation verified independent link loss and rejoin, fresh and negative contract fetches, and unchanged surviving native connection IDs. Simulation injects route snapshots; it does not emulate radio performance.
- Physical: a Windows x64 host with Intel AX200 and a private, password-protected local-only AP, a TCL phone running 0.20, and Samsung Galaxy A15 running 0.13. The actual Windows native executable used core revision `8b296fa6f89234705eac0fc56aedfd3fa5af20ee`. The dual-link phone had two native peers and distinct station and P2P interfaces. A freshly published benign test website was delivered from the isolated Windows node to the offline phone. Windows retained the same native peer ID beyond ten minutes, avoiding the earlier AP cutoff.
- Reverse test: the dual-link phone enabled 5G and restored public bootstrap while both local links stayed up. It loaded a third-party public Freenet app; the isolated Windows node with exactly that phone as its sole native peer fetched the app (HTTP 200, 26,876 bytes including the sandboxed HTML, 2.6 seconds). Two other contract requests had returned 503 before the successful control. This proves reverse contract delivery, not an internet proxy or a cache-miss speed benchmark.
- The AP and isolated Windows processes were stopped; the dual-link phone retained its direct Wi-Fi interface and native process was observed running. After mobile data was also disabled, the user reported the second phone loaded and ran the same third-party app without a required remote-server startup. Application-specific multiplayer behavior was not tested. Temporary lab firewall rules were removed.

## Remaining work

Automated reconnection after router loss, WAN handoff without restart, actual peer-count categories, concurrent hardware capabilities, guest isolation testing, and measured range/throughput/battery on multiple devices. The private router prototype currently admits only one manually pinned station. Do not deploy it as an open public AP or depend on it for emergency communications.
