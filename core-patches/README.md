# Building the native Mesh core

Upstream: [freenet/freenet-core v1.0.2](https://github.com/freenet/freenet-core/tree/9350ed4417521b0a3fbd505045d2fd888ca38440), exact base commit `9350ed4417521b0a3fbd505045d2fd888ca38440`. The [patch](freenet-core-v1.0.2-live-routes.patch) reproduces the complete source changes in the locally tested native commit `e967ef4512876f23df974507ed70d5d3680c8462` (including the fresh-contract continuity regression and the Android network-scoped UDP adapter). This does not require an unpublished binary or a separate repository. Preserve the upstream AGPL license and notices.

## Prepare the source

Run from the Android fork checkout on a Linux x86-64 build host with Git, Rust, CMake/Clang and Android NDK r28c installed:

```sh
MESH_REPO="$PWD"
git clone https://github.com/freenet/freenet-core.git freenet-core-build
cd freenet-core-build
git checkout --detach 9350ed4417521b0a3fbd505045d2fd888ca38440
git apply --check "$MESH_REPO/core-patches/freenet-core-v1.0.2-live-routes.patch"
git apply "$MESH_REPO/core-patches/freenet-core-v1.0.2-live-routes.patch"
```

Use Rust 1.100.1 (the pinned upstream toolchain), Android NDK 28.2.13676358, API 28, target `aarch64-linux-android`. Set `ANDROID_NDK_HOME` to the NDK installation directory. Build the native executable (not a JNI library):

```sh
rustup target add aarch64-linux-android
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC_aarch64_linux_android="$TOOLCHAIN/aarch64-linux-android28-clang"
export CXX_aarch64_linux_android="$TOOLCHAIN/aarch64-linux-android28-clang++"
export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
cargo build --locked --release -p freenet --bin freenet --target aarch64-linux-android
"$TOOLCHAIN/llvm-strip" target/aarch64-linux-android/release/freenet
"$TOOLCHAIN/llvm-readelf" -h -l target/aarch64-linux-android/release/freenet
mkdir -p "$MESH_REPO/android/app/src/main/jniLibs/arm64-v8a"
cp target/aarch64-linux-android/release/freenet "$MESH_REPO/android/app/src/main/jniLibs/arm64-v8a/libfreenet.so"
sha256sum "$MESH_REPO/android/app/src/main/jniLibs/arm64-v8a/libfreenet.so"
```

Check for an AArch64 PIE executable with interpreter `/system/bin/linker64` and 16 KiB LOAD alignment. Use the resulting executable SHA-256 as the Gradle `liveCoreSha256` setting documented in the root README. The exact build hash depends on toolchain and build metadata; do not substitute the stock upstream Android binary.

The tested binary was compiled using Rust 1.100.1 in an official Rust Linux container, NDK r28c, and a locked dependency graph. Native continuity tests use isolated Docker networks and a harmless test contract. The patch includes the test runner and route-catalog tests. Refer to the patched core's `docs/architecture/transport/local-mesh-route-lab.md`.

## Windows build from the shared source

Use the same patched checkout on a Windows x64 development host with Rust 1.100.1, the MSVC C++ toolchain and the upstream build prerequisites. For a native debug executable:

```powershell
cargo +1.100.1 build --locked -j 2 -p freenet --bin freenet
Get-FileHash -LiteralPath target\debug\freenet.exe -Algorithm SHA256
```

The final shared core was compile-checked on Windows. The physical Windows test used the immediately preceding source revision, `8b296fa6f89234705eac0fc56aedfd3fa5af20ee`, with the same native live route protocol and compatible receiver; 0.20 adds Android-specific scoped sockets. The exact historical Windows patch is available in the 0.13 source tag. The Windows radio adapter is separate from the Rust engine. See the router laboratory notes. Do not treat a fresh Windows compilation of the final revision as physically tested until it is retested.
