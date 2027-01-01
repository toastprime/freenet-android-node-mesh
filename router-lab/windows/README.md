# Windows private router laboratory (0.20)

Review the [architecture and tested limits](../../docs/live-native-mesh.md) before building. This is a source-only laboratory adapter for private, owned hardware. The Windows helper retains a single explicitly approved station association; the Android phone discovers downstream peers through Wi-Fi Direct. The native Freenet core handles contracts; neither adapter routes general IP traffic.

## Build

- Install the Visual Studio 2022 MSVC C++ build tools and Windows SDK, then run `build-retained.cmd`. `build\private_ap_retained.exe --check` checks the publisher without advertising. The helper is based on Windows Wi-Fi Direct APIs and requires supported hardware.
- Compile the signed control-frame classes and `RouterControl.java` with a local JDK supporting Ed25519/X25519. `test-control.ps1` is the original laboratory self-test script (adjust its JDK location to your installation if needed). It tests signing, identity pinning, replay/tamper rejection, subnet checks, X25519 derivation and atomic snapshot writing without network access.
- Build the Freenet executable as described in [shared core source](../../core-patches/README.md). The physical Windows test used the immediately preceding core revision; the final common patch includes the Android-scoped socket extension, which is compile-checked on Windows.

## Private test requirements

Do not start an AP until its isolation has been verified. Use a password-protected, local-only AP with no Internet Connection Sharing or IP forwarding. Use a dedicated private subnet that does not overlap existing interfaces; restrict incoming traffic to the exact lab interface and necessary control/native ports using explicitly approved temporary firewall rules. The node dashboard must stay on loopback. Do not join a production LAN, enable a public guest network, or change existing firewall defaults.

1. Start `private_ap_retained.exe --start-private-lab` only in an isolated test environment. It generates a private session SSID and password, requires operator confirmation and stops on Enter. Keep the password private.
2. Prepare an isolated node with `RouterControl --prepare <private-state-folder>` (run the Java class `win.freecushion.meshnative.RouterControl` with the compiled classes on its classpath). The state folder must be a new direct child of `%LOCALAPPDATA%\FreeMeshRouterLab`. It contains generated identity material; do not copy it between nodes or publish it.
3. Use that exact state folder's config/data/log directories and `local-mesh.routes` snapshot with the patched Freenet executable. Use a separate UDP port bound to the actual private interface, loopback-only HTTP/API, no WAN bootstrap, and disabled telemetry and auto-update. Refer to the core documentation and `freenet network --help`; do not restart or repurpose your existing node.
4. Pin the Android app's session-specific public control key in `RouterControl --serve-private-lab <local-ip> <prefix-length> <native-udp-port> <phone-control-public-key> <private-state-folder>`. Configure the returned router public key, private interface address and AP settings on Android's opt-in Router Node screen. Follow Android's system association prompt. No private keys or shared passwords are embedded in source.
5. Confirm real native connections on both radios; test only benign contracts from owned lab devices. Separately verify that unrelated host/LAN services and ordinary internet access are unavailable. Stop the AP before removing its temporary rules; stop only the isolated processes and preserve local diagnostics if needed.

The [two-link Docker regression](../sim/two-link-docker-test.cjs) uses isolated bridges and generated keys, not physical radios. It expects a local Docker Desktop Linux context, a volume containing the previously built test binaries, and a benign fixture contract WASM. Read the script before use. It does not publish ports or change host network settings.

No public guest deployment, automated multi-client admission, packaged Windows router installer or Linux/OpenWrt port is provided at this milestone.
