# Freenet Android Node — Mesh Edition

**Experimental, unofficial fork of [HostFat's Freenet Android Node](https://github.com/HostFat/freenet-android-node).** Thanks to HostFat and the original Android contributors for the interface, node management, diagnostics and storage features, and to the [Freenet Project](https://github.com/freenet/freenet-core) for the native engine and protocol. This fork is independent of, and not endorsed by, either upstream project.

## Native mesh (0.13)

Mesh Edition runs a full Freenet node with Wi-Fi Direct as an additional transport for nearby phones. Internet-connected nodes advertise for nearby offline peers. A phone without internet can start its native node, discover peers and fetch Freenet contracts through a nearby node.

- **One persistent Freenet process.** Android discovers and authenticates nearby radio endpoints; the Rust core adds and removes those routes while running rather than restarting on each mesh change.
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
2. Build the APK using the instructions below (or use an explicitly identified 0.13 test APK if available). Install it on both devices. Review Android's installation prompt. The fork uses its own application ID.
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
  -PcoreVersion=1.0.2-mesh-8b296fa6f \
  -PappVersionName=0.13-native-live-routes -PappVersionCode=13
```

On Windows use `gradlew.bat` and quote each `-P...` argument. The generated debug APK is `android/app/build/outputs/apk/debug/app-debug.apk` relative to the repository root; your local signing key and compiled hashes may differ from the tested binary. Keep report-token and release-key variables unset for local test builds.

The upstream automatic release/bump workflows are not used here: they would build or distribute a stock core instead of this patched one. This prototype is intentionally built and tested explicitly.

## Testing and limitations

- 140 Android unit tests passed; the ARM64 native executable and APK alignment/signature were verified.
- A real three-node backend test passed: an offline node fetched a fresh contract via a dual-link node, lost the radio route, failed to fetch a different uncached contract while isolated, then recovered after rejoin. The middle node retained the same upstream connection and process.
- Initial physical 0.13 testing on TCL and Samsung Galaxy A15 confirmed offline startup, an authenticated nearby link, recovery after failed association, and user-reported working, fast browsing. Continuous WAN handoff, multi-client/multi-hop radio behavior, long-duration battery and locked-screen reliability still require on-device testing.

See [native architecture and verification](docs/live-native-mesh.md) for details and artifact checksums. This is a development prototype, not a security audit, anonymity guarantee or emergency communications system.

## Credit and license

- [HostFat/freenet-android-node](https://github.com/HostFat/freenet-android-node) — upstream Android app, v1.0.2.
- [freenet/freenet-core](https://github.com/freenet/freenet-core) — native Freenet engine, v1.0.2.
- [toastprime/freenet-android-node-mesh](https://github.com/toastprime/freenet-android-node-mesh) — experimental mesh integration.

The project and native core changes remain under GNU Affero General Public License v3.0. See [LICENSE](LICENSE), [NOTICE](NOTICE), and the upstream core's license notes. The Freenet name and mark belong to the Freenet Project.
