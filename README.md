# Freenet Android Node — Mesh Edition

**An experimental, unofficial fork of [HostFat's Freenet Android Node](https://github.com/HostFat/freenet-android-node).** Huge credit to HostFat and the original Android app contributors for the interface, node management, diagnostics, and storage features. The Freenet engine itself is the work of the [Freenet Project](https://freenet.org) and its [core contributors](https://github.com/freenet/freenet-core).

This fork is independent of both projects. It is not an official Freenet release or endorsed by the upstream developers.

## What makes this different?

The upstream Android app runs a full Freenet node over your usual internet connection. Mesh Edition adds **Wi-Fi Direct peer discovery and native Freenet routing between nearby phones**, even when one has no internet or mobile service.

- **No hotspot or ISP connection required between the phones.** Nearby compatible phones discover one another and establish a direct Wi-Fi radio link.
- **Both phones are full Freenet nodes.** There is no permanent client/server role. If one phone has an allowed internet connection, it can also connect to public Freenet peers and route Freenet traffic for the offline phone.
- **Existing Freenet apps work normally.** The original local API stays on `http://127.0.0.1:7509/`. River, Radica, and other Freenet apps can use the node without a mesh-specific protocol.
- **Original Android app controls are retained.** Use the familiar node settings, resource limits, storage, logs, configuration editor, and identity backup.
- **Separate app storage and identity.** No root, system-wide VPN, access to contacts, SMS, or personal photos is required.

This is **Freenet-only routing**, not general internet sharing. It does not replace a cellular carrier, provide ordinary web access, or guarantee anonymous communication.

```mermaid
flowchart LR
    A["Offline phone<br/>Full Freenet node"] <-->|Wi-Fi Direct, native Freenet UDP| B["Online phone<br/>Full Freenet node"]
    B <-->|Internet uplink| C["Public Freenet peers"]
    D["River / Radica / browser"] -->|localhost:7509| A
```

## Quick installation and test

This is a development prototype. A public signed-release APK has not been published yet. Build the mesh APK from this repository using the instructions below; an APK from the upstream project is the original app, not Mesh Edition.

1. Use two ARM64 Android phones with Wi-Fi Direct support. Android 16 was used in the initial physical test.
2. Install the **Freenet Mesh Lab** APK on both phones. Android may ask to allow installation from your file manager; review that prompt. The fork has its own application ID, so it can coexist with the upstream app.
3. **Stop any other Freenet node on each phone** before starting the fork. Only one node on a phone can use localhost port 7509. Back up valuable profiles and identities; uninstalling the old app is not necessary.
4. Optional but recommended: use a separate protected Android profile, such as Samsung Secure Folder or a work profile. Install your Freenet browser/apps and the node inside the same profile.
5. Give the app the Android permissions needed for Wi-Fi Direct and foreground operation: Nearby Devices, precise foreground location (required by some devices), and notifications. The mesh does not read GPS coordinates.
6. Keep one phone connected to Wi-Fi or mobile data. On the other, turn on airplane mode, turn the **Wi-Fi radio back on**, and disconnect from the ordinary Wi-Fi network. Start the node on both phones and accept Android's peer-connection prompt if it appears.
7. Wait for both nodes to show connected peers. First startup may take a little while. On the offline phone, open `http://127.0.0.1:7509/` or launch a compatible Freenet app in the same profile.

Use the original side menu to manage network and bandwidth policies, connection limits, UDP port, and node schedule. Stop the app from its controls or persistent notification when done. If discovery stalls, check that the radio is enabled, both phones are running the same mesh build, the earlier node is stopped, and the necessary Android permissions are granted.

## Build it yourself

Use Android SDK 36, JDK 17, and the included Gradle wrapper. The first mesh version uses the unchanged ARM64 prebuilt Freenet 1.0.2 engine from the [upstream v1.0.2 Android release](https://github.com/HostFat/freenet-android-node/releases/tag/v1.0.2).

```sh
git clone https://github.com/toastprime/freenet-android-node-mesh.git
cd freenet-android-node-mesh
```

Download the upstream APK and verify it against the upstream release checksums. Extract **only** `lib/arm64-v8a/libfreenet.so` from that APK into `android/app/src/main/jniLibs/arm64-v8a/libfreenet.so` in this checkout. The expected executable SHA-256 is `ACDA0345593EE1A71B379923CD2CB595A8497B6A078F6214B1780C1ADF857FAC`.

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest \
  -PprebuiltNode=true -PcoreVersion=1.0.2 -Pabis=arm64-v8a \
  -PappVersionName=0.1-mesh-fork -PappVersionCode=1
```

On Windows, use `gradlew.bat` and quote each `-P...` argument. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Its signing key is local to your build machine. Review the source and build it yourself if you prefer not to trust someone else's binary.

See [MESH-LAB.md](MESH-LAB.md) for architecture, build notes, and test results. The [upstream development guide](https://github.com/HostFat/freenet-android-node/blob/v1.0.2/docs/DEVELOPING.md) describes the base application and its development tools.

## Initial results and limitations

- 114 Android unit tests passed.
- Native three-node relay proven in an isolated local backend test.
- Physical test with an online TCL phone and an offline Samsung Galaxy A15: 15 Freenet peers on TCL, one direct peer on Samsung. River loaded on the offline device; Radica recognized the standard local node and loaded.

This is early experimental software. Physical multi-hop routing, prolonged background operation, battery usage, and security hardening need more testing. Freenet nodes may cache content from other peers; use the app's storage and bandwidth settings and stop it when appropriate. Do not rely on this prototype for emergency communications.

## Credit and license

- [HostFat / Freenet Android Node](https://github.com/HostFat/freenet-android-node) — upstream Android implementation, UI and app features.
- [Freenet Project / freenet-core](https://github.com/freenet/freenet-core) — underlying Freenet engine and protocol.
- [Freenet Android Node Mesh](https://github.com/toastprime/freenet-android-node-mesh) — experimental mesh transport integration.

The project remains licensed under the **GNU Affero General Public License v3.0**. See [LICENSE](LICENSE) and [NOTICE](NOTICE). The Freenet name and mark belong to the Freenet Project. We are grateful to the original authors for making this work possible.
