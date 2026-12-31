# Freenet Mesh Lab — experimental Android fork

Based on HostFat/freenet-android-node **v1.0.2**, commit
`11cf04fd1f9f4056b8d3d3fc1e3c1411420482be`. The ARM64 Freenet core is unchanged
(SHA-256 `ACDA0345593EE1A71B379923CD2CB595A8497B6A078F6214B1780C1ADF857FAC`).
Keep original attribution and licensing. This is an unofficial, locally signed
development fork; not a production release.

## What changed

- Original Compose settings, config editor, identity backup, diagnostics,
  battery/power policies, node repository and storage are retained.
- The Wi-Fi Direct sidecar discovers a nearby mesh peer and exchanges only
  the Freenet transport public key and negotiated UDP port. Peer addresses come
  from the observed direct socket. Sidecar peers expire when their link drops.
- One upstream NodeService owns one Freenet process and one shared
  `freenet/prebuilt/data` directory. Both sides are full routing nodes; an
  internet-connected phone adds official public bootstraps when allowed by the
  existing bandwidth/network policy.
- HTTP stays bound to `127.0.0.1:7509`, telemetry disabled, no arbitrary proxy,
  no contacts/photos/SMS access, no cross-profile data access.
- Random/saved/custom UDP preferences choose the port advertised over the
  mesh link. Changing it restarts discovery. Separate app identity
  `win.freecushion.freenetmesh` prevents overwriting a stock installation.

```mermaid
flowchart LR
    UI[Original Android UI and settings] --> NS[NodeService]
    NS --> D[Wi-Fi Direct discovery]
    D --> R[Live peer registry: socket IP, key, UDP port]
    R --> NS
    NS --> P[Single Freenet 1.0.2 process]
    P --> Data[Private contract, delegate and identity storage]
    P --> API[Loopback HTTP 7509]
    P <-->|Freenet UDP| B[Nearby phone]
    P <-->|If allowed validated WAN| G[Public Freenet bootstrap and peers]
```

## Build on HOTBOX

Place the verified prebuilt ARM64 executable at
`android/app/src/main/jniLibs/arm64-v8a/libfreenet.so`. Obtain it from the
official upstream Android v1.0.2 release, not an unverified binary.
Build using the existing Gradle wrapper:

```powershell
cd android
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest "-PprebuiltNode=true" "-PcoreVersion=1.0.2" "-Pabis=arm64-v8a" "-PappVersionName=0.1-mesh-fork" "-PappVersionCode=1"
```

Before physical testing, stop the separate regular Freenet node and Native
Mesh Lab prototype on both phones; install inside the same protected profiles
as before. Start the fork on both phones. Leave the main phone online and
the spare phone disconnected from the router with its Wi-Fi radio available
for Wi-Fi Direct. No permanent gateway or peer role.

## Initial lab validation (2026-12-30)

- Android prebuilt-mode Gradle build and 114 unit tests passed.
- Three isolated native Freenet 1.0.2 processes on Windows demonstrated
  retrieval of a fresh contract through an intermediate peer, with the direct
  upstream route blocked for the receiving node.
- Physical two-phone test: TCL reported 15 Freenet peers; the Samsung in
  airplane mode with only Wi-Fi Direct reported one peer. The tester opened
  River on Samsung at the standard 7509 local interface and reported that
  Radica discovered the node and loaded normally.

Known limits: first startup can take time; no physical third-hop relay,
continuous handoff, battery endurance, audit, or production security proof.
The app is for Freenet routing, not a system-wide internet proxy.
