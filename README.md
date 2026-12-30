# Lights

An Android app to control Tuya / Smart Life **Bluetooth** bulbs locally: no cloud, no account in the app, no Wi-Fi and no hub. The app does not even ask for the internet permission.

It is a small alternative to Smart Life for the cheap RGB+CCT bulbs that use Tuya's *Beacon Mesh* protocol. Smart Life is needed once per bulb, to pair it. After that, the phone talks straight to the bulb.

<p>
  <img src="docs/home.png" width="190" alt="List of bulbs, each one tinted with the color of its light">
  <img src="docs/light.png" width="190" alt="Controls of one bulb: on and off, tone and brightness">
  <img src="docs/add.png" width="190" alt="Form to add a bulb: name, local key and MAC address">
  <img src="docs/detect.png" width="190" alt="Detection screen listening for the bulb">
</p>

## Features

- A list of your bulbs, with a button to switch each one or all of them.
- Brightness and white tone, from warm to cool, on each bulb's own screen.
- Shows what really happened: a light only changes in the app once the bulb has answered.
- Home screen widget with only the lights you choose, one tap to switch each. Place as many as you like, for example one per room.
- Finds the mesh key, the bulb's node and the sender by itself. You only type the local key.
- Light and dark mode, following the phone. English and Spanish.
- About 1 MB, with nothing running in the background.

Colors are left out on purpose: the app is about white light.

## Will it work with my bulb?

It should if **all** of these are true:

- Smart Life controls it over Bluetooth and not over Wi-Fi. If you turn off the phone's Bluetooth, Smart Life asks you to turn it back on.
- A Bluetooth scanner such as nRF Connect cannot connect to it.
- When Smart Life sends an order, a scanner on another device sees an advertisement with a list of 13 odd 16-bit UUIDs.

It does **not** work with Wi-Fi, Zigbee or Matter bulbs, with Bluetooth devices that need a connection, or with the older *Beacon* protocol (P1).

| Tested | Result |
|---|---|
| Generic "8003 pwmRGBCW" E27 bulb, RGB+CCT, 2700–6500 K, with a Galaxy S24 | On, off and white mode work. The bulb answers the app's search and reports its new state |

Still to be confirmed on real hardware: detecting the first bulb by listening to Smart Life on another device. It is covered by unit tests, and the method itself was checked with orders captured on a computer.

If you try another bulb, open an issue and say how it went. **Never post your keys.**

## Install

You need Android 8.0 or later and a phone that can send Bluetooth LE advertisements. Most can; if yours cannot, the app tells you.

Build it from source as explained [below](#build) and copy the APK to your phone.

## Add a bulb

The app includes this same guide under **Help**.

You will need a free Tuya developer account and, **for the first bulb only**, a second phone or tablet with Smart Life. A phone cannot hear the orders it sends itself, so the app has to listen while another device sends them.

1. **Pair the bulb with Smart Life**, as usual. Pairing creates the keys. Do not reset or pair the bulb again afterwards, because the keys would change.
2. **Create a cloud project.** Sign up at [platform.tuya.com](https://platform.tuya.com/cloud/); this account is separate from your Smart Life account. Open *Cloud* and create a cloud project with *Smart Home* as the development method and the data center of your region.
3. **Link your Smart Life account.** In the project, go to *Devices → Link App Account → Add App Account* and scan the code from the *Me* tab of Smart Life.
4. **Note the bulb's details.** In Smart Life, open the bulb, tap the pencil and then *Device information*. Copy the *Virtual ID* and the *MAC address*.
5. **Get the local key.** On the website, open *Cloud → API Explorer*, find *Query Device Details* under device management, paste the Virtual ID and run it. The answer contains `local_key`, which has 16 characters.
6. **Add it in the app.** Tap **Add**, type the name, the local key and the MAC address, and follow the instructions on screen:
   - *First bulb:* turn it off and on with Smart Life **from the other device**. The app needs to hear both orders.
   - *Next bulbs:* they answer by themselves in a few seconds, as long as you typed their MAC address.

Tuya changes its website from time to time, so a menu may have a slightly different name.

### Shortcut with Home Assistant

If you use Home Assistant, the [tuya-local](https://github.com/make-all/tuya-local) integration can give you the local key without a developer account:

1. Add the integration and choose the cloud-assisted setup.
2. Type the *User Code* that Smart Life shows under *Settings → Account and Security*, and scan the QR code with Smart Life.
3. Choose the bulb. It has no IP address, so the search for it on your network will fail; continue anyway.
4. Copy the *Local key* from the form with the device's details. There is no need to finish adding it there.

Then skip steps 2, 3 and 5 above. This app does not offer that login itself because it would need internet access and the identifier that Tuya gave to Home Assistant.

## Troubleshooting

| Problem | What to try |
|---|---|
| Tuya answers with a permissions or subscription error | Extend the free *IoT Core* trial under *Cloud → Cloud Services*. Some people report that choosing *Smart Home Basic Service* in the API Explorer's drop-down list also works |
| Detection stays on "Listening…" | Use Smart Life on **another** device, with both devices near the bulb. Wait a couple of seconds between orders |
| "Its orders do not match this local key" | Check the 16 characters, and that you are switching the right bulb. If it was paired again, its key changed |
| The bulb stopped responding after using Smart Life | *Help → Resend*. Bulbs ignore any order whose number is not higher than the last one they heard, and this lets the app catch up |
| A light says "Not responding" | The bulb did not answer after two attempts, so the app keeps its previous state. Check that it has power and that the phone is near it. If you have used Smart Life, see the previous row |
| The app says On but the light is off | It was probably switched off at the wall or from another app, and the app was not listening at that moment |
| The light flickers | See [below](#about-flicker) |

### About flicker

The app stops transmitting as soon as the bulb answers, and never for more than a few seconds, so it cannot make a light flicker continuously. Cheap bulbs dim by switching their LEDs on and off very quickly, and that is more noticeable at low brightness. Compare the light at 100% and at 20%, and with the same brightness set from Smart Life. If it only flickers when dimmed, the bulb is the cause.

## Privacy and security

- The keys are stored only in the app's private storage on your phone, and are excluded from Android's cloud backups. They are not encrypted beyond what Android itself does.
- Treat the keys like passwords: anyone with them and within Bluetooth range can control the bulb.
- Uninstalling the app erases the keys and the order counter. Save the keys first. To start over with a bulb, add it again and detect it with Smart Life on another device, so the app learns the current counter.
- On Android 8 to 11 the system requires the location permission to scan for Bluetooth devices. The app never reads your location.

## Build

You need JDK 17 or 21 and the Android SDK (platform 35).

```sh
git clone https://github.com/amoran0/Alternative-to-SmartLife-app.git
cd Alternative-to-SmartLife-app/app-bluetooth
echo "sdk.dir=/path/to/Android/Sdk" > local.properties   # or set ANDROID_HOME
./gradlew testDebugUnitTest assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It is signed with your local debug key, which is fine for your own phone. To distribute it, set up your own signing key. Android only installs an update over a version signed with the same key.

## How it works

Orders are not sent through a connection. The phone broadcasts a short Bluetooth LE advertisement and the bulb listens for it. Each one carries an encrypted 26-byte frame, disguised as a list of 13 16-bit service UUIDs:

| Bytes | Content |
|---|---|
| 0 | Header: frame type and hop count |
| 1–2 | Sender |
| 3–4 | Node: the bulb's address in the mesh |
| 5–6 | Counter, which must always go up |
| 7 | Command type. Type 6 asks the bulb to report its new state; type 5 does not |
| 8 | CRC-8 of the payload |
| 9–24 | Payload, encrypted with XXTEA using the **local key**, then xored with the **mesh key** |
| 25 | CRC-8 of the frame, calculated before the xor |

The app first sends each order asking for an answer. If the bulb does not report back, a ping checks whether it is there, and the order is repeated once. Only one frame is on air at a time, because a bulb ignores any counter lower than the last one it heard, even in orders for other bulbs.

The local key belongs to one bulb and only Tuya can provide it. The mesh key is shared by all the bulbs in a home, and the app works it out. The content of an "on" or "off" order is known in advance, so encrypting it with the local key and xoring the result with what Smart Life sent leaves the mesh key. One "on" and one "off" that give the same key confirm it.

| File | Purpose |
|---|---|
| [`P2.kt`](app-bluetooth/app/src/main/java/com/home/lights/P2.kt) | The protocol: encryption, checksums and frames |
| [`Learner.kt`](app-bluetooth/app/src/main/java/com/home/lights/Learner.kt) | Works out the mesh key, node and sender |
| [`Dispatcher.kt`](app-bluetooth/app/src/main/java/com/home/lights/Dispatcher.kt) | Sends orders one at a time and waits for the bulbs to answer |
| [`Lights.kt`](app-bluetooth/app/src/main/java/com/home/lights/Lights.kt) | Stored bulbs, sending and scanning |
| [`HomeScreen.kt`](app-bluetooth/app/src/main/java/com/home/lights/HomeScreen.kt), [`LightScreen.kt`](app-bluetooth/app/src/main/java/com/home/lights/LightScreen.kt), [`SetupScreens.kt`](app-bluetooth/app/src/main/java/com/home/lights/SetupScreens.kt) | The screens |
| [`Widget.kt`](app-bluetooth/app/src/main/java/com/home/lights/Widget.kt), [`WidgetSetup.kt`](app-bluetooth/app/src/main/java/com/home/lights/WidgetSetup.kt), [`WidgetTap.kt`](app-bluetooth/app/src/main/java/com/home/lights/WidgetTap.kt) | The home screen widget, the choice of its lights and what a tap does |

## Credits

The protocol was worked out by other people. This app is an independent implementation based on what they published:

- [AzaOne/tuya-beacon-mesh-p2-controller](https://github.com/AzaOne/tuya-beacon-mesh-p2-controller): protocol specification and the test vector used in the unit tests.
- [rplevka/tuya-ble-mesh](https://github.com/rplevka/tuya-ble-mesh): how to get the keys.
- [bbangert/universal_proxy](https://github.com/bbangert/universal_proxy): detailed protocol notes.

This project is not affiliated with or endorsed by Tuya. Smart Life and Tuya are trademarks of their owners.
