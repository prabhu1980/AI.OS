# AIOS integration · 0.3.0-alpha

AIOS targets iOS 27.2.1 on the iPhone 14 profile using the [iDroid v0.8 runtime by tiann and contributors](https://github.com/tiann/iDroid/tree/5513f0fb126205b2e983ee9810548dd8be78907d). Android owns the kernel, SIM, radios and app permissions. **Boot and end-to-end iOS behavior still need verification on a supported ARM64 phone.** See [test evidence](STATUS.md) and [component credits](CREDITS.md).

## Start a session

Use **Start here** for setup. A configured installation can open its existing guest directly. The Android package and guest storage path stay the same across updates. Back up important data before upgrading.

Once the guest signals Home Screen readiness, AIOS queues its bundled **AIOS Link 0.3** app once per build. A queued status confirms staging only. Open Link in iOS to connect. If it is missing after setup or a guest reset, choose **Apps → Install or update AIOS Link**. This build ships one companion.

The session menu can open Android controls, launch up to eight pinned Android apps and float iOS on devices with picture-in-picture. Android apps run on Android. The guest installer accepts compatible, unencrypted packages. Use trusted packages and test data because the host and guest share an app sandbox.

## Calls, messages and accounts

| Action | What happens |
| --- | --- |
| Call with SIM | Select a number in Link or enter one. Android shows the number for review. Direct calls require phone permission and a separate **Call now** tap. The Android dialer is also available. Use Android Phone for short or emergency numbers. |
| Messages | Link prepares an Android SMS draft. Review and send in Android. An iOS Shortcut for calls opens the dialer. A Shortcut for SMS opens a draft. Neither action sends automatically. |
| Message previews | Opt in under **Sync** and grant Android notification access. AIOS forwards only eligible new message notifications from the default SMS app while Link is active and AIOS is focused, unlocked and outside picture-in-picture. When a sender label is a recognized 10–15 digit phone number, only its last two digits are shown. Link clears the preview after 30 seconds or when inactive. AIOS asks Link to clear the preview on Android focus loss. This is best effort. There is no history or retry queue. |
| FaceTime and Apple Account | Share or paste a FaceTime invitation to join in Chrome or Edge. **Start here** opens Apple Account and iCloud websites in an Android browser. Native Apple Account sign-in, iCloud sync, App Store downloads, iMessage, FaceTime and Apple Watch pairing are unavailable. |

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
