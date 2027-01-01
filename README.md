# Sofa

[Guide](docs/GUIDE.md) · [Website](https://sofa-seven-sigma.vercel.app)

A clean home screen for Android TV and Google TV that also turns any phone into its remote, with movie search.
Everything runs on the TV. No computer has to stay on.

So far it has been used on a Mi TV and tested on an Android emulator. Other brands are not yet tested.

## Set up (about 10 minutes, once)

**On the TV** (menu names differ a little between makes)
1. Settings > Device Preferences > About. Press OK on **Build** seven times.
2. Settings > Device Preferences > Developer options. Turn on **USB debugging** (and **Network/ADB debugging** if listed).
3. Settings > Network. Note the IP address, such as `192.168.1.50`.

**On the Mac**, on the same Wi-Fi as the TV, run these in this folder:

| Command | What it does |
|---|---|
| `./tv.sh connect 192.168.1.50` | Connects. Tick **Always allow** on the TV |
| `./tv.sh look` | Lists what could be turned off. Changes nothing |
| `./tv.sh install` | Installs Sofa and opens its welcome screen. On Android 13 or newer it offers to turn on Sofa's accessibility service |
| `./tv.sh stremio` | Opens Stremio in the TV's Play Store. Install it and sign in. If the Play Store won't load, the Android TV file from stremio.com works too |
| `./tv.sh clean` | Turns off ads and tracking, asking about each one |
| `./tv.sh home` | Makes Sofa the home screen |
| `./tv.sh undo` | Turns everything back on |

**On the phone**, on the same Wi-Fi: scan the code on the TV, then use Share > Add to Home Screen.
The TV then asks one question. Tick **Always allow** and choose **Allow**, or the arrow buttons won't work.
To connect another phone later, open **Phone remote** on the TV.

In the router, reserve the TV's IP address. If it changes, the phone's icon stops working and the code must be scanned again.

## Good to know

- The TV shows its connect code at the top right whenever no phone has the remote open. It comes back about a minute after the last phone leaves.
- The big picture at the top is a popular movie, changing every 15 seconds. Press Up, then Left or Right to browse, and OK to open it in Stremio. Pictures come from Stremio's public catalogue; without internet the background is plain.
- The first five apps sit in the dock. Favourites come first.
- On Android 13 or newer, Sofa's accessibility service handles the arrows, OK, Back and typing without debugging. Android also lets such a service read the screen. Power, input and number keys still need debugging.
- If the TV only offers Wireless debugging, pair the Mac first with `adb pair`. Its port changes after a restart.
- `undo` before uninstalling Sofa. Otherwise the TV could be left without a home screen.
- Nothing is deleted from the TV. Apps are only turned off, and `state/` records which.
- Streams come from whichever add-ons are on the Stremio account. Stremio lists them on the TV.
- Without the accessibility service, arrow buttons need USB debugging to stay on. Volume, Home and opening movies work either way.
- With debugging on, other devices on the Wi-Fi can ask to connect to the TV. Only accept prompts you started.
- The remote's link contains its code. Anyone on the Wi-Fi with that link can control the TV.
- Hold OK on a tile, or use the Apps tab on the phone, to change favourites.
- On the phone's Remote page, **Type** sends letters to the TV as you type and **123** is a number pad. Select the text box on the TV first. Some apps only accept their own on-screen keyboard.
- Typing on the TV takes English characters only. Movie search on the phone takes any language.

## Change it

`./build.sh` rebuilds `sofa.apk`; then `./tv.sh install`. The phone page is `app/assets/index.html`.
Keep `sofa.keystore`: updates must be signed with the same file.
