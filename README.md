# Freenet Android Node — Mesh Edition

**Experimental, unofficial fork of [HostFat's Freenet Android Node](https://github.com/HostFat/freenet-android-node).** Thanks to HostFat and the original Android contributors for the interface, node management, diagnostics and storage features, and to the [Freenet Project](https://github.com/freenet/freenet-core) for the native engine and protocol. This fork is independent of, and not endorsed by, either upstream project.

## Native mesh (0.20 experimental)

Mesh Edition runs a full Freenet node with Wi-Fi Direct as an additional transport for nearby phones. Internet-connected nodes advertise for nearby offline peers. A phone without internet can start its native node, discover peers and fetch Freenet contracts through a nearby node. Version 0.20 adds an opt-in private router link over ordinary local-only Wi-Fi, alongside the existing direct radio connection.

- **One persistent Freenet process.** Android discovers and authenticates nearby radio endpoints; the Rust core adds and removes those routes while running rather than restarting on each mesh change. A network-scoped UDP socket handles the private router link without binding the whole process to that network.
- **Both phones run full nodes.** No permanent master or hotspot. A permitted internet uplink can connect a phone to public Freenet peers and serve nearby offline nodes.
- **Existing apps and settings.** The local API remains at `http://127.0.0.1:7509/`; River, Radica and other Freenet clients use the normal protocol and API. Upstream controls, identity backup, resource limits, storage and diagnostics remain.
- **App-private data.** No root, system-wide VPN, general internet proxy, or access to contacts, SMS or personal photos. Native Freenet stores contracts in its own app storage. Android requires Nearby Devices, precise foreground location and notification permission; the app does not read GPS coordinates.

```mermaid
flowchart LR
    A["Offline phone: full Freenet node"] <-->|Wi-Fi Direct / native Freenet UDP| B["Online phone: full Freenet node"]
    B <-->|Allowed internet uplink| C["Public Freenet peers"]
    D["Local browser or Freenet app"] -->|localhost:7509| A
```

The mesh carries **Freenet traffic only**, not ordinary web browsing or cellular calls. A real change of the allowed Internet interface may still require a controlled native restart to enforce network policy; nearby mesh topology alone does not.

## Quick installation and test

1. Use two ARM64 Android phones with Wi-Fi Direct; the tested devices run Android 16.
2. Build the APK using the instructions below (or use an explicitly identified 0.20 test APK if available). Install it on both devices. Review Android's installation prompt. The fork uses its own application ID.
3. Stop any other Freenet node on each phone before starting Mesh Edition; the usual localhost port 7509 cannot be bound by two nodes on the same device. There is no need to uninstall the original app or erase its data.
4. If desired, install the node and Freenet apps/browser together in a protected profile, such as Samsung Secure Folder or an Android work profile.
5. Start the node and grant the required Android permissions. Accept any Android Wi-Fi Direct association prompt. Keep one phone online; on the other enable airplane mode, then enable the **Wi-Fi radio** without connecting to an ordinary Wi-Fi network.
6. Once a radio peer is authenticated, open a Freenet contract on the offline phone using the local browser/API. The local dashboard can be available before a peer is connected; it is not proof of Internet access.

Use the side menu to adjust network, storage, bandwidth and power policies. Stop the node with the app controls or notification. Freenet nodes may cache contracts; use appropriate storage limits.

## Build from source

The current APK uses a modified Freenet core based on upstream **1.0.2**, not the stock upstream binary. The [complete native source patch and build instructions](core-patches/README.md) show how to apply the changes to the pinned upstream checkout and build the ARM64 executable. No previous APKs, signing keys, compiled node binaries, device logs or local data are committed.

With Android SDK 36, JDK 17 and the included Gradle wrapper, place your built native executable at `android/app/src/main/jniLibs/arm64-v8a/libfreenet.so`. Compute its SHA-256, then:

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest \
  -PprebuiltNode=true -PliveMeshCore=true -Pabis=arm64-v8a \
  "-PliveCoreSha256=YOUR_VERIFIED_EXECUTABLE_SHA256" \
  -PcoreVersion=1.0.2-mesh-e967ef451 \
  -PappVersionName=0.20-native-scoped-router -PappVersionCode=20
```

On Windows use `gradlew.bat` and quote each `-P...` argument. The generated debug APK is `android/app/build/outputs/apk/debug/app-debug.apk` relative to the repository root; your local signing key and compiled hashes may differ from the tested binary. Keep report-token and release-key variables unset for local test builds.

The upstream automatic release/bump workflows are not used here: they would build or distribute a stock core instead of this patched one. This prototype is intentionally built and tested explicitly.

## Router prototype

An ordinary local-only Wi-Fi station link and a downstream Wi-Fi Direct link can coexist on compatible Android hardware. A Windows router runs the same Freenet engine family and a separate WinRT radio/control adapter. This is not a general-purpose IP router.

```mermaid
flowchart LR
    W[Windows isolated router: native Freenet] <-->|Local-only Wi-Fi / native UDP| T[Android dual-link node]
    T <-->|Wi-Fi Direct / native UDP| S[Offline Android node]
    T <-->|Optional permitted mobile/Wi-Fi uplink| P[Public Freenet peers]
```

The Windows adapter is a private laboratory prototype, not a production router or public hotspot. See [Windows build and test notes](router-lab/windows/README.md). Public guest admission, unattended multi-client capacity, Linux/OpenWrt adapters and WAN handoff improvements are future work.

## Testing and limitations

- 152 Android unit tests passed; ARM64 executable hash, 16 KiB alignment and v2 APK signature verified.
- Isolated three-node backend tests verified fresh-contract relay, independent route removal and rejoin, and unchanged surviving connections.
- Physical test: Windows local-only AP, Android 0.20 dual-link node, and an offline Android 0.13 node. A fresh website was delivered from the isolated Windows node across both radio links. The Windows native connection stayed established for over ten minutes.
- With mobile data enabled on the dual-link phone, the isolated Windows node retrieved a third-party Freenet app through its sole native peer (HTTP 200, 2.6 seconds). The same app subsequently loaded on the offline phone after the private AP was stopped and mobile data was turned off.

These results establish **Freenet contract delivery**, not arbitrary IP forwarding, general Internet access, or a guarantee of multiplayer latency. More hardware, range/throughput, battery, reconnect and security testing is required. A real WAN policy change may still require a controlled native restart. Do not rely on this prototype for emergency communications.

See [native architecture and verification](docs/live-native-mesh.md) for details and artifact checksums. This source milestone does not ship a signed public APK or compiled Windows executable.

## Credit and license

- [HostFat/freenet-android-node](https://github.com/HostFat/freenet-android-node) — upstream Android app, v1.0.2.
- [freenet/freenet-core](https://github.com/freenet/freenet-core) — native Freenet engine, v1.0.2.
- [toastprime/freenet-android-node-mesh](https://github.com/toastprime/freenet-android-node-mesh) — experimental mesh integration.

The project and native core changes remain under GNU Affero General Public License v3.0. See [LICENSE](LICENSE), [NOTICE](NOTICE), and the upstream core's license notes. The Freenet name and mark belong to the Freenet Project.
