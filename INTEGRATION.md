# AIOS integration · 0.5.0-alpha

**0.5 has passed isolated radio tests. It has not run on a physical phone.** Apple Account sign-in, Siri, calls from Apple Phone and delivery to Apple Messages remain unverified. Use Android Phone and Messages for carrier service.

AIOS targets the iPhone 14 profile with iOS 27.2.1 using the [iDroid v0.8 runtime by tiann and contributors](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). Android owns the kernel, SIM, radios and app permissions. See [test evidence](STATUS.md), [compatibility](COMPATIBILITY.md) and [credits](CREDITS.md).

**Earlier phone test.** A signed 0.2 to 0.4.0 update preserved the existing guest. Link showed Android’s Wi-Fi route and speaker and reached Apple over HTTPS. Apple Phone produced no modem connection and both SIMs stayed idle. The Apple Account form opened, but Continue stalled. The 0.4.1 Android setup patch was tested on an emulator.

## Start a session

Use **Start here** for setup. A configured installation can open its existing guest directly. The Android package and guest storage path stay the same across updates. Back up important data before upgrading.

After the iOS Home Screen is ready, AIOS queues **AIOS Link 0.4 (build 4)** once per companion build. The same Link build ships in 0.4 and 0.5. A queued status confirms staging only. Open Link inside iOS to use its controls. If it is missing, choose **Apps → Install or update AIOS Link**. The modem transport runs independently of the Link window.

The session menu can open Android controls, launch up to eight pinned Android apps and float iOS on devices with picture-in-picture. Android apps run on Android. The guest installer accepts compatible, unencrypted packages. Use trusted packages and test data because the host and guest share an app sandbox.

## Apple services and the side button

The [firmware build](tools/firmware.py) brings in iDroid’s [v17 launch policy](https://github.com/tiann/iDroid/blob/03b47fa93074ccf5f3d329d1106899e22150f652/tools/fwprep/launchd.go#L228-L243). It restores on-demand jobs for Apple Account, AuthKit, iCloud, push and identity services. [AIOS adds](tools/services.py) the Siri knowledge, speech synthesis, Core Speech and Siri App Intents jobs, plus CommCenter, its mobile helper, callservicesd and imagent. On-demand jobs can start when requested. Their presence cannot establish that Apple accepts a sign-in or that a phone line works.

On a cold boot the firmware helper refreshes the launch cache from its saved original. If that original is missing, the helper cannot recreate jobs already removed from the guest. The [startup check](BUILD.md) logs only counts for these three service groups to the Android `AIOSJobs` tag. These counts indicate configuration only.

The profile still [marks Setup Assistant complete](https://github.com/tiann/iDroid/blob/5513f0fb126205b2e983ee9810548dd8be78907d/tools/fwprep/data.go#L67-L76). Activation and device identity are unchanged. **Leave Apple Account fields blank.** Android setup has no web login.

With iOS visible and unlocked, release both volume keys, open the floating quick menu and tap **Hold side**. The [side-button control](src/SideButton.java) waits up to 600 ms for the panel to regain focus, then holds the guest’s side key for 1.2 seconds. A volume key, focus loss, pause, picture-in-picture or teardown cancels the hold. Key events stay bound to the same panel connection. **Siri activation and speech are unverified.** Apple Intelligence is unsupported on this [iPhone 14 profile](https://support.apple.com/en-in/121115).

## What the QMUX modem layer does

QMUX carries QMI requests and responses between a guest modem client and Android. A guest must open a channel before it can subscribe to messages or request a call.

The [kernel overlay](tools/kernel_overlay.py) exposes `/dev/qmux1` and `/dev/qmux2` to recognized iOS CommCenter executable paths. The [channel opener](kernel/aios_radio.h) connects to [RadioLink](src/RadioLink.java) over local packet sockets. Both ends check the Android user ID.

When both app-owned sockets are present, only CommCenter’s IOKit registry gains an `AppleBasebandPCIControl` service and two `AppleBasebandPCIInterface` services for `qmux1` and `qmux2`. The [adapter](kernel/aios_pci.h) supports type-0 clients, open and close, and synchronous nonblocking packet reads and writes up to 4,096 bytes. Asynchronous calls and out-of-line buffers are unsupported. Firmware preparation replaces the removed baseband node with a marker, `AIOS,virtual-baseband`. The original Apple baseband node stays deleted so BBUpdater has no firmware personality to boot. [What that marker can and cannot do](EMULATION.md).

| QMI service | Implemented behavior |
| --- | --- |
| Control | [QmiSession](src/QmiSession.java) reports DMS, NAS, WMS, Voice and UIM, allocates and releases clients, and clears clients and subscriptions on channel sync or disconnect. |
| DMS | [QmiDms](src/QmiDms.java) reports operating mode online, UIM initialization complete, and the null IMEI `000000000000000`. |
| UIM | [QmiUim](src/QmiUim.java) reports one present card and a ready USIM with no secrets. |
| Network Access Service (NAS) | [QmiNas](src/QmiNas.java) answers supported-message, signal, home-network and serving-system queries. Voice is registered on test network 001/01. Packet attachment follows Android only when cellular data is actually connected. |
| VOICE | [Dial](src/QmiVoice.java) returns one simulated call id. Indications then report originating, alerting and conversation. End call finishes it. The number is not stored and Android is not asked to dial. |
| WMS | A client must enable new-message reports and select a supported point-to-point delivery route. Exactly one channel must be subscribed. [QmiSms](src/QmiSms.java) encodes validated incoming 3GPP SMS segments as WMS event reports. Android handles the network acknowledgement. |

On Android 13 or later, [AndroidRadio](src/AndroidRadio.java) uses [READ_BASIC_PHONE_STATE](https://developer.android.com/reference/android/Manifest.permission#READ_BASIC_PHONE_STATE) for a single read per serving-system query. The active and default data subscriptions must agree, with a stable connected state and known network type. Otherwise the query reports information unavailable. No subscription identifier leaves Android. There is no continuous listener or cached reading.

The [radio test](tests/radio/) used a synthetic client on an Android emulator. It covered both interfaces, version discovery, short reads, missing phone-state permission, dial review and failure, WMS delivery and pause/resume. A real CommCenter connection, guest call lifecycle, audio routing and SMS conversation have not been demonstrated. AIOS never reads the keypad, simulates taps or writes to the Messages database.

## New SMS and consent

**Copy new SMS to iOS** is off by default. It appears under **Sync** only when exactly one WMS client is ready or the option was previously enabled. The option stayed unavailable without a subscribed client. After explicit confirmation, Android must also grant permission to receive SMS. No notification permission is used for this path.

The [receiver](src/CarrierSms.java) listens for protected Android SMS broadcasts only while the iOS session is focused, visible and unlocked, outside picture-in-picture. It accepts complete, ordered batches of up to 16 supported GSM-7 or UCS-2 text segments. It skips unsupported formats, flash messages, binary data and malformed batches. It reads no SMS history and keeps no retry queue. Messages missed while disconnected or paused are not imported later.

**Full SMS can include verification codes.** If a compatible guest saves a message, the sender and contents can remain in its history after you switch sharing off. Turn the option off under **Sync** to stop forwarding and revoke Android SMS permission in Settings if desired. The temporary previews below have a separate consent flow.

## AIOS Link controls and browser handoffs

| Action | What happens |
| --- | --- |
| Call with SIM | Select a number in Link or enter one. Android shows the number for review. Direct calls require phone permission and a separate **Call now** tap. The Android dialer is also available. Use Android Phone for short or emergency numbers. |
| Messages | Link prepares an Android SMS draft. Review and send in Android. An iOS Shortcut for calls opens the dialer. A Shortcut for SMS opens a draft. Neither action sends automatically. |
| Message previews | Opt in under **Sync** and grant Android notification access. AIOS forwards only eligible new message notifications from the default SMS app while Link is active and AIOS is focused, unlocked and outside picture-in-picture. When a sender label is a recognized 10–15 digit phone number, only its last two digits are shown. Link clears the preview after 30 seconds or when inactive. AIOS asks Link to clear the preview on Android focus loss. This is best effort. There is no history or retry queue. |
| FaceTime | Share or paste a FaceTime invitation to join in Chrome or Edge. Native FaceTime, iMessage, iCloud sync, App Store downloads and Apple Watch pairing remain unsupported. |

**Android notification access covers all apps.** Turning previews off stops forwarding. Revoke Android access separately in Settings. Message and clipboard filters can miss sensitive text. Disable both before handling secrets. On Android 8–12, hiding the guest from Recents also blocks screenshots while previews are enabled.

## Text and files

- Enable **Live Clipboard** on both sides. Copy plain text and return to active Link within 60 seconds. Exchange stops on focus loss and skips conflicts, marked sensitive Android clips and likely secrets. Named pipes carry up to 4,087 UTF-8 bytes. iOS may request paste permission.
- AIOS uses an offline text classifier to suggest actions for selected or shared text. The separate Link inbox holds one draft up to 16 KiB. A new draft replaces the previous one. The host moves each submitted request out of the guest mailbox and deletes the copy after reading. Unprocessed requests or an interrupted read can leave data on disk. The host checks request age, schema, focus and up to 256 recent IDs.
- In **Files**, choose a local folder for read-only browsing. Link can list file and subfolder names eight entries at a time. Each copy requires Android approval and goes to **Files → On My iPhone → AIOS**. Initialize On My iPhone first. Manual document and vCard transfers are also available.
- For two-way sync, choose a separate empty local folder or one named AIOS. AIOS copies eligible top-level files both ways, including approved copies from browsing. Sync runs on return and about every 20 seconds while AIOS is open. It allows 512 entries per side and copies up to eight files totaling at most 512 MiB per pass.
- Sync preserves existing files, versions conflicting edits and never propagates deletions. It compares size and modification time, so edits preserving both can be missed. Disconnect each folder separately to release access. Copies remain.

## Network and hardware

Android supplies the default network's IPv4 routes and DNS information. The runtime clears stale routes on a switch and suppresses plaintext DNS fallback when Android reports active or strict Private DNS. Link's network summary describes **Android**. To check guest connectivity, tap **Test iOS internet** in Link. It sends a single HTTPS HEAD request to `www.apple.com/library/test/success.html` and rejects redirects. A successful response verifies that endpoint only. VPNs, captive portals, IPv6-only networks and live handovers need guest testing.

Use Link to open Android Wi-Fi, mobile data and Bluetooth controls. Stock iOS switches cannot control the radios. Choose a connected Bluetooth output for guest media or follow Android routing. **Read accessory battery** requests one reading from a selected paired Bluetooth LE device with a compatible battery service. A successful reading is available to Link for 90 seconds. Guest apps have no general Bluetooth scanning access.

Android exposes camera and sensor checks. Capture, audio, motion and haptics need physical testing. Adaptive considers RAM, heat and Battery Saver. Responsive requests 2× rendering and low-latency display and touch handling. Manual uses runtime settings. Refresh and scale choices apply at boot. Android can limit display requests as the phone heats up. [Developer options](https://developer.android.com/studio/debug/dev-options) diagnostics are read-only.
