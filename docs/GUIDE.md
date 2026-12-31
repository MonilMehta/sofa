# Set up Sofa on an Android TV or Google TV

Sofa puts your favourite apps first on your TV and turns your phone’s browser into a remote. You can try both **before changing what the Home button does**.

There’s no prebuilt APK (Android installer). You’ll build one on a Mac. Once Sofa is running, the Mac can be off. Keep the project folder for updates and for [undoing changes](#restore-the-tv-and-remove-sofa).

[Mac setup](#1-get-the-mac-ready) · [TV setup](#2-prepare-the-tv) · [Install](#3-connect-and-install) · [Phone](#4-connect-a-phone) · [Everyday use](#everyday-use) · [Troubleshooting](#troubleshooting)

## Before you start

- Sofa has been used on a Mi TV and tested on an Android emulator. **Other brands are not yet tested.** Fire TV is not covered.
- Gather your **Android TV or Google TV**, its physical remote, a Mac and a phone with a current browser. Sofa declares Android 6 (API 23) as its minimum. Setup needs a TV that accepts Android Debug Bridge (ADB) connections over the network, through network debugging on port **5555** or Wireless debugging.
- Join the **same trusted home Wi-Fi** on all three devices. Guest networks may block communication between them. Internet is needed for setup downloads, artwork and catalogue searches.
- **Stremio is optional.** You need it enabled on the TV to open movies or shows from Sofa. The home screen, remote and search work independently.

### Decide how much control to allow

**Network debugging gives more access than a remote.** An authorised [ADB connection](https://developer.android.com/tools/adb) can run commands and install apps. Other devices that can reach the TV can request access. Approve only prompts you just initiated. “Always allow” remembers that device’s key. Never forward ports 5555 or 8765 through your router.

**Keep the QR code, link and shortcuts private.** The link contains the same access code for every phone. Anyone with the link who can reach the TV can control it. The remote uses [unencrypted HTTP](https://developer.android.com/privacy-and-security/risks/cleartext-communications) on port **8765**. Someone who can intercept that traffic could read the code and what you type. Use the TV’s own keyboard for passwords.

You can switch debugging off after installation. The home screen and phone page stay available.

**Android 13 or newer:** `install` offers to turn on Sofa’s accessibility service. With it, arrows, OK, Back and typing work with debugging off. Android also lets such a service read what is on screen. Power, input and number keys still need debugging, and holding OK does not work without it.

| With debugging off | With debugging authorised and on |
| --- | --- |
| Sofa can still request volume, mute, playback controls, Sofa Home and app or movie launches. Some TVs restrict background launches. | You also get arrows, OK, swipes, Back, typing, numbers, power and input switching. |

## 1. Get the Mac ready

1. On the [Sofa repository](https://github.com/MonilMehta/sofa), choose **Code → Download ZIP**. Open the ZIP in Finder. Keep the extracted folder containing `tv.sh`, `build.sh` and `app` somewhere private.
2. Install [Android Studio for Mac](https://developer.android.com/studio) in Applications and finish its setup wizard. It includes a [Java Development Kit (JDK)](https://developer.android.com/build/jdks). You don’t need to create a project or install Gradle.
3. Open **More Actions → SDK Manager** on the welcome screen, or **Tools → SDK Manager** in an open project. Note the **Android SDK Location**. In the [SDK Manager](https://developer.android.com/studio/intro/update), select the following packages, click **Apply** and finish the downloads.

   | Tab | What to install | Why |
   | --- | --- | --- |
   | SDK Platforms | A recent Android SDK Platform, such as API 36 | Provides `android.jar` for the build |
   | SDK Tools | Android SDK Build-Tools, a stable version such as 36.1.0 | Provides `aapt2`, `d8`, `zipalign` and `apksigner` |
   | SDK Tools | Android SDK Platform-Tools | Provides `adb` to connect and install |

4. Open **Terminal** on the Mac. Type `cd` followed by a space, drag the extracted Sofa folder from Finder into Terminal, then press Return. Run `ls` and check that you see both scripts.
5. Paste these lines into Terminal. If SDK Manager showed a different location, put that full path inside the first pair of quotes. The second line selects Android Studio’s JDK.

   ```sh
   export ANDROID_HOME="$HOME/Library/Android/sdk"
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
   ```

   Repeat steps 4 and 5 in each new Terminal window. The build reads `ANDROID_HOME` or defaults to the path above. For `adb`, `tv.sh` checks your command search path, then the default Mac SDK folder.

6. Check the tools.

   ```sh
   java -version
   javac -version
   command -v keytool zip
   adb version
   ```

   Expect Java, compiler and ADB versions, plus paths for `keytool` and `zip`. JDK 21 works with the example SDK above. The compiler must support `--release 11`. Installing ADB alone won’t build Sofa.

## 2. Prepare the TV

1. Using the physical remote, open **Settings → Device Preferences → About**. Select **Build** and press **OK** seven times to reveal Developer options. Menu labels vary.
2. Go back to **Device Preferences → Developer options**. Turn on **USB debugging** and, if listed, **Network debugging** or **ADB debugging**.
3. Open **Settings → Network** and note the TV’s current IPv4 address (four numbers separated by dots). If possible, reserve this address for the TV in your router’s settings. Phone shortcuts depend on it.

## 3. Connect and install

In the same Terminal window, replace `TV_IP` with the TV’s address. Leave off the port. The script adds `5555`.

If the TV only offers **Wireless debugging**, choose **Pair device with pairing code** there and run `adb pair ADDRESS:PORT` with what it shows. Then pass the address **and port** from the main Wireless debugging screen to `./tv.sh connect`. That port changes after a restart. Sofa’s own debugging connection uses port 5555, so on such a TV rely on the accessibility service.

```sh
./tv.sh connect TV_IP
```

**First approval, for the Mac.** If the TV asks about debugging, use the physical remote to allow your Mac. Select **Always allow** only if you trust this Mac for future connections. The script waits up to 40 seconds. Check that **Connected to** shows the expected TV before continuing.

```sh
./tv.sh look
./tv.sh install
```

- `look` is optional. It lists recognised packages without changing the TV and saves the full app list in `state/all-packages.txt`.
- `install` runs `./build.sh` if `sofa.apk` is missing, then installs that file. It requests permission to appear over other apps and an exemption from idle restrictions for the remote. Even if Terminal says “Installed”, check for errors above that line and look for **Use your phone as the remote** on the TV. If needed, open Sofa from the TV’s apps.

**Back up `sofa.keystore` and `state/` privately.** The first build creates the signing key. Updates need that same file, and its password is in the public build script. The state folder stores TV details and the records needed to restore apps and the previous home screen.

## 4. Connect a phone

1. On the same Wi-Fi, scan the TV’s QR code and open the link. It already contains the code. To connect manually, open `http://TV_IP:8765` in the browser with the TV’s address in place of `TV_IP`. Enter the eight characters shown on the TV and tap **Connect**.
2. **Second approval, for Sofa itself.** A few seconds after the first phone connects, Sofa tries to connect to the TV’s own debugging service. For full controls, wait for Android’s actual prompt on the TV. Tick **Always allow from this computer** and choose **Allow** with the physical remote. Sofa’s picture of the prompt is only an example.
3. Test **Remote → Arrows** on the phone. With debugging authorised, the selection should move on the TV. Save the remote using **Share → Add to Home Screen** or the browser’s menu if available. A bookmark works too.

To skip pairing, choose **Do this later**. To add another phone, open the **Phone remote** tile below the apps. The small QR code near the clock also returns about a minute after the last phone stops contacting Sofa.

## Everyday use

**On the TV**, press OK to open an app. Hold OK on its tile to add or remove a favourite. The first five tiles form the dock. Favourites come first, followed by other apps alphabetically. Move down for more apps, **Phone remote** and **TV settings**.

**On the phone**, use the three tabs at the bottom.

| Tab | What to do |
| --- | --- |
| **Remote** | Use **Arrows** and **OK**, or switch to **Touch** to swipe and tap. Hold an arrow to repeat. **Home** opens Sofa even if the physical Home button still opens the old screen. |
| **Remote → Type** | Select a text field on the TV first. Letters appear as you type. Tap **Enter** to submit. Try English letters, numbers and common symbols. Some apps require their own keyboard. **123** sends individual number keys. |
| **Apps** | Tap an app to open it on the TV. Tap the star beneath it to change its favourite status. |
| **Watch** | Browse popular movies and shows or search for a title. You can use other languages here. Tap a poster to see details. |

### Open a movie or episode

Run `./tv.sh stremio` on the connected Mac to open the TV’s Play Store listing if Stremio isn’t already enabled. Choose **Install** on the TV, open Stremio and sign in. Return to Sofa.

- On the phone, choose **Watch on the TV** for a movie. For a show, pick a season and tap an episode, or use **Open on the TV** if no episodes are listed. The phone switches to Remote. If Stremio shows a list, use the arrows and OK to choose. What plays depends on Stremio and your add-ons. Sofa supplies no streams.
- On the TV, popular movie art normally changes about every 15 seconds. When **Watch** is visible, press Up from the dock, browse with Left or Right and press OK to open the title in Stremio.

The phone sends searches to Stremio’s online Cinemeta catalogue. The TV fetches movie art online too. **Watched lately** saves up to 12 titles sent from that browser. It doesn’t measure playback or sync progress.

## Optional changes to the TV

Try Sofa first. Run these commands on the connected Mac. Press Return at a `[y/N]` prompt to decline.

- **Make Sofa the default.** Run `./tv.sh home`. Press Home on the physical remote when asked. If Sofa appears, answer **n**. If the old home appears, answer **y** to review which home apps to disable. Only agree if Sofa works and you recognise the old launcher. The script also offers the home screen your TV was using, whatever its make. On Google TV, turning its home screen off can stop a remote’s YouTube button working. The script tries to re-enable recorded launchers if the switch fails. Test Home again.
- **Disable selected packages.** Run `./tv.sh clean`. It asks about individual recommendation, tracking and related packages, then offers to review optional apps. Choose **y** only for items you want off. This can remove features you use and won’t block all ads. It disables packages for the main TV user.

When you’re done with the Mac, run `adb disconnect TV_IP:5555` with the TV’s address. This closes the Mac’s connection. The TV’s debugging setting and Sofa’s own connection are separate.

### Update Sofa

Copy your original `sofa.keystore` and `state/` into the new source folder. Repeat the Terminal and connection steps. Run `./build.sh`, wait for **Built sofa.apk**, then run `./tv.sh install`. Otherwise the installer will reuse any existing APK.

## Restore the TV and remove Sofa

**Restore and test the original home screen before uninstalling Sofa.** Otherwise you could leave the TV with no working home screen.

1. Use the original project folder with its `state/` records. Turn debugging back on if needed and repeat `./tv.sh connect TV_IP` with the TV’s address.
2. Run `./tv.sh undo`. It tries to re-enable the packages recorded for this TV, restore the saved home screen and turn off Sofa’s accessibility service. Retry if it reports failures. Check **Settings → Apps** (including system apps) for anything still disabled.
3. **Even if Terminal reports success, press Home on the physical remote.** If Sofa still opens, keep it installed. Re-enable the original home app in Settings and select it as the default Home app if offered. Only continue once Home reliably opens the original screen.
4. To keep Sofa as a regular app, stop here. To remove it, use **Settings → Apps → Sofa → Uninstall**. Remove Stremio separately if you added it and no longer want it. `undo` leaves both apps installed and doesn’t reverse Sofa’s permission to appear over other apps or its idle exemption.
5. Turn off network and USB debugging. If you want the TV to forget all previously trusted computers, use **Revoke USB debugging authorisations** if available.
6. Remove any router reservation you added. Delete phone shortcuts, bookmarks, history entries and site data for the TV address. On the Mac, close Terminal to drop the temporary settings. After verifying the restore, you can discard the ZIP and project folder if you no longer need the signing key or records.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Terminal says “No such file” or “Permission denied” | Check the folder with `ls`. If both scripts are present but aren’t executable, run `chmod +x build.sh tv.sh`. |
| Missing `adb`, `android.jar`, build tools or Java errors | Recheck the three SDK packages and repeat the Terminal exports. The build picks the highest numbered platform and latest non-RC Build-Tools it finds. |
| Connection refused or timed out | Wake the TV, check the current address and debugging switches, then retry and watch for the Mac approval. A wireless pairing screen alone doesn’t guarantee port 5555 is available. Sofa doesn’t implement that pairing flow. |
| QR link or saved icon won’t open | Check Wi-Fi, guest isolation and browser access to the local network. Open **Phone remote** and scan again. If the address changed, replace the old shortcut. |
| The TV’s address changed | Connect again at the new address. Undo records follow the TV, not its address. If `undo` asks about older records, say yes only if they were made on this TV. |
| Volume works but arrows don’t | Check debugging, or on Android 13 or newer run `./tv.sh install` again and accept the accessibility service. On **Watch**, tap **Ask again on the TV** if shown, or select **Ask again** on the TV. If there’s no prompt, restart the TV and reopen Sofa. |
| Plain background, missing Watch button or no results | Check internet on the TV and phone. The TV’s **Watch** button also needs Stremio enabled. Try fewer search words or **Search on the TV instead** if offered. |
| An update fails with a signing error | Restore the original `sofa.keystore` and rebuild. If it’s lost, follow the safe removal steps before a fresh install. |
| Someone has the remote link | Clearing a shortcut doesn’t revoke access. In TV app settings, clear Sofa’s app data, then reopen it and reconnect trusted phones. This resets favourites and setup too. |
