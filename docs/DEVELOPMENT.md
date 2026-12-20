# Lapdroid development

From the repository root, build both apps with `./build_all.sh`, Windows alone with `make -C windows`, or Android with `./android/build.sh`. See the build scripts for their toolchain requirements.

## Lapdroid Remote

Run `bash android/build_remote.sh` with JDK 17, zip and Android SDK tools. Set `ANDROID_JAR` to an API 34 android.jar and `BUILD_TOOLS` to the SDK build-tools directory. The script creates `.build/Lapdroid-Remote-debug.apk` using an explicit list of shared UI and protocol sources plus the Remote source set. Keep the two source sets separate because they implement different Bluetooth connections.

Remote connects to the Windows server as a Bluetooth client. The only declared permissions are BLUETOOTH on API 26–30 and BLUETOOTH_CONNECT on newer Android versions. It cannot receive phone-control input and does not include the overlay, Accessibility service, or input method. Use the Android system keyboard. While connected, it replies to the Windows battery and round-trip probes. Disconnect on the home screen when finished.

For a signed Remote release, set REMOTE_KEYSTORE and REMOTE_STORE_PASS. For the full release, set LAPDROID_KEYSTORE and LAPDROID_STORE_PASS. Store private material outside the checkout. Verify the signer's certificate against the previous release before labeling an APK as an upgrade. Separate signing identities are used for the 0.4.0 fresh install and Remote packages.

## PC input regression test

From the repository root in a shell with JDK 11+ and MinGW (POSIX threads), generate Android frames and compile the Windows test.

```sh
mkdir -p .build
p=android/app/src/main/java/com/antigravity/btbridge
javac --release 11 -d .build "$p/Protocol.java" "$p/PcCommands.java" tests/PcFrames.java
java -cp .build com.antigravity.btbridge.PcFrames .build/frames.bin
x86_64-w64-mingw32-g++ -std=c++17 -static tests/pc_input.cpp -o .build/pc-test.exe
```

On Windows run `.build/pc-test.exe .build/frames.bin`. It substitutes an event recorder for SendInput. Check both Bluetooth connection directions on hardware, including disconnect during drag, revocation during typing, Android IME composition, switching to PC-to-phone capture, and reconnecting without a grant.

Test grant transitions with assertions enabled.

```sh
javac --release 11 -d .build "$p/InputAccess.java" tests/InputAccessTest.java
java -ea -cp .build com.antigravity.btbridge.InputAccessTest
```

For the native layout test, run the following from the repository root, then run `.build/window-test.exe` on Windows. The test creates a hidden window and checks the tabs, input defaults and bounds at three widths without connecting.

```sh
make -C windows src/resources.o
x86_64-w64-mingw32-g++ -std=c++17 -DUNICODE -D_UNICODE -static tests/window.cpp \
  windows/src/{bluetooth_manager,input_capture,ui_window,logger,stylus_injector}.cpp \
  windows/src/resources.o -o .build/window-test.exe \
  -lws2_32 -lbthprops -lcomctl32 -lgdi32 -luser32 -lshell32 -lole32 -ldwmapi -luxtheme
```

The Android manifest defines the minimum supported Android version and required Bluetooth, overlay, and Accessibility permissions.

For packaging and distribution, see the [store submission guides](store-submissions/). Publishing bundles and submission recipes do not imply a live store listing.
