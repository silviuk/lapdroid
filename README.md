[**Website & downloads ↗**](https://silviuk.github.io/lapdroid/) · [Latest release](https://github.com/silviuk/lapdroid/releases/latest)

[![Support on Ko-fi](docs/assets/ko-fi.svg)](https://ko-fi.com/silviuvlasceanu)

# Lapdroid

Control your Android phone with your Windows laptop’s keyboard and touchpad, or use your phone as a keyboard and mouse for Windows. Type messages, tap, drag, and scroll over Bluetooth—no Wi-Fi needed.

**Windows + Android · Bluetooth**

## What you can do

- **Type and point from your laptop.** Use your laptop keyboard to type on the phone and your touchpad to move its on-screen pointer.
- **Use familiar mouse controls.** Left-click to tap, right-click to go Back, and middle-click to go Home. Use your touchpad to scroll through pages.
- **Connect over Bluetooth.** The two apps connect directly over Bluetooth RFCOMM. The Android app doesn’t ask for Internet access.

## Choose an Android edition

- **Lapdroid-Remote.apk** supports Android-to-PC keyboard, touchpad and pen input with Bluetooth permission only. Use the default Windows server role.
- **Lapdroid-FreshInstall.apk** also supports PC-to-phone control. This build has a different signing certificate from 0.3 and cannot upgrade it in place. Removing an installed app deletes its settings. Google Play Protect may restrict sideloaded Accessibility apps. Keep protection enabled.

Both 0.4.0 APKs are signed with release keys distinct from the previews. Remote can coexist with the full app.

## Connect once, then choose a direction

Use matching builds of both companions. This version advertises a dedicated Lapdroid Bluetooth service and cannot connect to older versions that used the generic serial service.

1. Choose **Pair device** and pair in Bluetooth settings. On Android allow Nearby devices.
2. On Windows choose **Connect**. On Android select the paired PC and tap **Connect to PC**. The last selected device is remembered. The Windows Home screen shows the phone battery when available and the Bluetooth round-trip time.
3. Check the connected device before granting access. Choose the direction below. Disconnecting clears all grants.

The defaults are Windows Server and Android Client. To connect in the other order, disconnect, open **Advanced** on both devices, set Android to Server and Windows to Client, then select the paired phone in Windows. These roles only affect who initiates the connection.

### Control the phone from Windows

Choose **Control phone** on Android. Follow the prompts for pointer overlay and Accessibility, return to Home, and approve the connected PC. Direct Input is optional. On Windows choose **Control phone** or press F12 while Lapdroid has focus. Press F12 to release capture. Quick phone actions remain available until you choose **Stop phone control** on Android or disconnect.

### Control Windows from Android

1. On Windows choose **Control PC** to grant the connected phone keyboard and mouse access. On Android open **Control PC**. No overlay or Accessibility permission is needed for this direction.
2. Tap the text field to use your current Android keyboard. If Lapdroid Direct Input is selected, tap **Choose keyboard** and select a typing keyboard. Committed text goes to the focused Windows app.
3. Tap Ctrl, Alt, Shift or Win, then another key. For example, Ctrl, Shift and Esc opens Task Manager. Swipe the key rows to reach navigation keys and F1–F12. Hold a favorite to edit or reset it. Paste uses the Windows clipboard.
4. Slide to point, tap to click, hold and move to drag, or slide two fingers to scroll. **Pad** expands the touchpad and **Keys** restores the toolbar. Settings saves speeds, scrolling direction, tap, drag, haptic feedback, sticky modifiers and Ctrl+Enter behavior.

Some keyboards buffer a word until it is committed. Elevated apps and the Windows secure desktop may reject simulated input.

### Draw on Windows

Choose **Graphics tablet** in Windows and then on Android. Windows shows whether Windows Ink or mouse fallback is active.

Choose **Stop control** on Windows to revoke keyboard, mouse or tablet access. The Windows tray menu also provides direction controls and disconnect. To switch from controlling Windows to controlling Android, stop control first, then approve the PC on Android.

### Install with WinGet

```powershell
winget install --id silviuk.Lapdroid -e
```

Install the Android APK from the same [release page](https://github.com/silviuk/lapdroid/releases/latest).

## Before you start

Windows 10 or 11, Android 8.0 or later, Bluetooth on both devices, and both Lapdroid companion apps. Android overlay and Accessibility permissions are needed only to control the phone.

If the pointer or typing doesn’t work, check the Android permissions first. Download the APK for your phone; the AAB is for store publishing. Bluetooth behavior can vary between devices.

## More information

See [build and distribution notes](docs/DEVELOPMENT.md) and the [store submission guides](docs/store-submissions/).

Something not working, or have a suggestion? [Open an issue](https://github.com/silviuk/lapdroid/issues). If you’d like to support my work, [you can leave a tip on Ko-fi](https://ko-fi.com/silviuvlasceanu).

© 2026 Silviu Vlasceanu. [License](LICENSE).
