# Focus

Focus is an Android launcher for people who want more say over where their time goes. The home screen is a short text list of the apps you chose, and everything else stays closed. Changing your mind is always possible, but it takes a short wait, so it's a decision and not a reflex.

It is something you do for yourself. It adds friction. It is not an unbreakable lock (see [Limits](#limits)).

It installs from an APK. It needs no root, no device owner and no factory reset. It runs on Android 8.0 and later.

## What it does

- **Home screen:** allowed apps as text over your own wallpaper. Font, size, alignment, color and wallpaper can always be changed.
- **App blocking:** opening an app that isn't on the list goes back to the home screen.
- **Notifications:** removed unless the app is on a separate notification list. Calls always come through.
- **Website filter:** blocks ad, gambling, adult, fake news and social media domains with a local, DNS-only VPN.
- **Guard:** closes the settings pages that would switch Focus off. The rest of Settings works as usual.
- **Waiting period:** adding an app, opening a blocked one or taking a break is asked for first and confirmed after a wait. Removing things is always free.
- **Encouragement:** you can write down what matters to you. Focus shows your own words back when you are about to change something, along with how many days you have been at it. This stays on the phone.
- **Partner (optional):** someone you choose can confirm changes with a code instead of the wait, and gets a message when it happens. See [Adding a partner](#adding-a-partner).

## Setting up a phone

Allow about 10 minutes. You can stop at any page with **Finish later**, and continue by opening Focus from your apps.

**Before you start**

1. In Settings, set Private DNS to Automatic or Off if it uses a custom server.
2. Install the apps you will need. Installing one later takes a wait to open the app store, and another to allow the app.

**Install**

1. Install [Obtainium](https://github.com/ImranR98/Obtainium), add `https://github.com/josh-vin/focus`, and install Focus from it. You can also download the APK from [Releases](https://github.com/josh-vin/focus/releases), but then you have to update by hand.
2. Open Focus and follow the steps. Your home screen changes just before the end, and nothing is blocked until you tap **Turn on Focus** on the last page.

**Steps that need attention**

- **Allow restricted settings** (Android 13 and later). Android refuses the accessibility permission for apps from outside a store. The option that lifts this appears only after it has refused once. So tap *Try once*, close the "Restricted setting" message, tap *Open App info*, then ⋮ and *Allow restricted settings*.
- **Allowed apps.** Easy to forget: messages, clock (alarms don't show their screen if the clock app is blocked), camera, maps, banking, and Obtainium.

**Optional, on some phones**

- Turn on *Always-on VPN* for Focus in the VPN settings before the last step. Leave *Block connections without VPN* off, because Focus carries only DNS.
- On Samsung, add Focus to *Never sleeping apps* in the battery settings.

## Daily use

- Tap an app to open it. Hold it to move, rename or remove it. Removing never has to wait.
- Hold an empty spot to open Focus settings. Swipe down for notifications.
- If Android switches something off, the home screen says "Focus needs attention". Tap it to turn that part back on, with no wait.

| Change | Wait | What happens |
| --- | --- | --- |
| Open a blocked app | 5 minutes | Works for 15 minutes |
| Add an allowed app or a notification app | 15 minutes | Stays until it is removed |
| Pause all blocking | 15 minutes | For 15 minutes to 8 hours. The settings guard stays on |
| Add a partner | 15 minutes | Opens the partner page |
| Turn off Focus | 1 hour | Everything stops, and Focus can be uninstalled |

Ask for a change in Focus settings, come back after the wait, and confirm it there within 30 minutes. If you don't, it goes away by itself. There is one request at a time. A restart cancels a wait and ends a pass or a pause.

## Adding a partner

You don't need one. If you want someone to back you up, add them on the last page of setup or later in Focus settings, under **Partner (optional)**. They need to be there with their own phone for these steps:

1. They install an authenticator app, such as Google Authenticator, scan the QR code, and read you the 6-digit code. Only they should scan it, because a photo of it is as good as the partner. Focus blocks screenshots of that page. Both phones need the right time.
2. They enter their phone number to get texts, or subscribe in the [ntfy](https://ntfy.sh) app, which is also the backup when a text can't be sent.

From then on, every change in the table takes their current code instead of the wait, and they get a message about it. They also hear about it when protection was off for more than 10 minutes. Each code works once, and five wrong codes lock code entry for 10 minutes. Changing or removing the partner takes a code too.

## Limits

Someone determined can get around Focus. These work:

- **Safe mode.** Android doesn't start installed apps there. A partner, if there is one, is alerted at the next normal start.
- **adb from a computer,** if USB debugging was already on. The guard closes Developer options, so check that it's off before you finish.
- **Clearing data from recovery, or a factory reset.** Focus and its alerts are gone.
- **A second user or guest,** on phones that have them. Focus runs only for the user who installed it. Remove other users first.
- **Allowed apps with a browser inside.** Blocked domains stay blocked, but everything else on the web is reachable.
- **Proxies and other VPN apps,** if one is on the allowed list, or a website that nobody has put on a blocklist yet.

Things that work less than perfectly:

- The guard reads on-screen text, and most rules know only English. On a phone in another language, most pages won't be recognized. See the next section.
- Android shows a notification before Focus can remove it, so a blocked app may still buzz or flash briefly. Ongoing notifications, such as music or navigation, can't be removed.
- Android 14 and later hide the content of some pages, mainly permissions and default apps, from Focus. It can recognize those only by their title. The default home page has its own title, so it closes. Focus's own permission page doesn't, so SMS permission can be taken away there, and alerts then go through ntfy.
- An app that hides its whole window from accessibility services in the same way may not be blocked.
- A guarded page is visible for a moment before it closes.
- An approved social app needs its own domains, so those are unblocked while it's allowed. DNS can't tell apps apart, so a browser can reach them too. The table is in [`AppDomains.kt`](app/src/main/java/io/jvinnce/focus/core/AppDomains.kt).
- DNS goes to 1.1.1.1 and 9.9.9.9. On a network that blocks both, websites won't load.
- A video in picture-in-picture keeps playing after a pass ends.
- An alert needs a signal. With no network, it is sent once there is one.

## Adding guard rules for a phone

Phone makers rename and move settings pages. All rules are in one table, [`GuardRules.kt`](app/src/main/java/io/jvinnce/focus/guard/GuardRules.kt).

1. In Focus settings, tap **Version** seven times to open the window log.
2. Go to the page that should have closed, or that closed by mistake, then come back to the log. Each entry shows the package, the class, the title, and the rule that matched, if any.
3. Tap **Copy all** and find the entry.
4. Add a row to the table, or add the new text to an existing one:

   ```kotlin
   GuardRule(
       id = "vpn-settings-examplephone",
       packages = setOf("com.example.settings"),
       classes = listOf("ExampleVpnActivity"),               // part of the class name, or...
       text = listOf(listOf("title:VPN", "VPN profiles")),   // ...one hit from every inner list
   ),
   ```

   Menus often show a protected page as a row, like "VPN" on the network page. Match the page's title, or combine the word with something that only the page itself shows.
5. Add an example of the page to `closesProtectedPages` in [`GuardMatcherTest.kt`](app/src/test/java/io/jvinnce/focus/GuardMatcherTest.kt), and the menu that leads to it to `leavesTheRestOfSettingsAlone`.

If an ordinary system screen gets the "Not on your list" message, add its package to [`SystemPackages.kt`](app/src/main/java/io/jvinnce/focus/core/SystemPackages.kt).

## Building

You need JDK 17 and the Android SDK (platform 35).

```sh
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./scripts/device-test.sh      # on a spare phone or emulator; also needs ./gradlew assembleDebugAndroidTest
```

Each build downloads the current [StevenBlack hosts list](https://github.com/StevenBlack/hosts) and bundles it, so a new release also brings a fresh blocklist. To pin a version, add `-PblocklistRef=<commit>`.

### Signing key

Android accepts an update only if it is signed with the same key as the installed app. **If you lose this key, Focus has to be uninstalled and set up again to get another update.** Keep a backup of the file and its password.

1. Make the keystore. Choose a password when asked, and answer the name questions any way you like:

   ```sh
   keytool -genkeypair -v -keystore focus.keystore -alias focus \
     -keyalg RSA -keysize 4096 -validity 10000 -storetype PKCS12
   ```

2. Turn it into text:

   ```sh
   base64 -w0 focus.keystore > focus.keystore.txt    # Linux
   base64 -i focus.keystore -o focus.keystore.txt    # macOS
   ```

   In Windows PowerShell:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\focus.keystore")) | Set-Content -NoNewline focus.keystore.txt
   ```

3. On GitHub, open the repository's **Settings → Secrets and variables → Actions → New repository secret**, and add:

   | Name | Value |
   | --- | --- |
   | `FOCUS_KEYSTORE_BASE64` | The contents of `focus.keystore.txt` |
   | `FOCUS_KEYSTORE_PASSWORD` | The password you chose |
   | `FOCUS_KEY_ALIAS` | `focus` |
   | `FOCUS_KEY_PASSWORD` | The same password (PKCS12 uses one for both) |

4. Delete `focus.keystore.txt`. Never commit the keystore.

### Releasing

```sh
git tag v0.1.1 && git push origin v0.1.1
```

Or on GitHub: **Releases → Draft a new release**, type the new tag, choose `main`, and publish.

The [Release workflow](.github/workflows/release.yml) builds and signs the APK and attaches it to a GitHub Release, where Obtainium finds it. The version comes from the tag, which has to look like `v1.2.3`. If a release failed because a secret was missing, add the secret and re-run the failed job under **Actions**.

## License and credits

Focus is free software under the [GNU General Public License v3](LICENSE).

It is a modified version of [Olauncher](https://github.com/tanujnotes/Olauncher) by Tanuj M and contributors, forked in December 2026 from v6.11.5 (commit `480d897`). The first commits of this repository hold the unmodified source, so `git log` shows everything that changed.

The blocklist comes from [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT) and the lists it collects. QR codes are drawn with [ZXing](https://github.com/zxing/zxing) (Apache 2.0).
