# Esca

> The anglerfish dangles a glowing lure — the esca — and the prey that touches it is gone
> in milliseconds. Esca dialer answers the spam call, then drops it.

A replacement phone dialer for Android, built to replace the Pixel dialer's weak spam
handling. Spam calls are **answered and hung up** instead of being sent to voicemail, with
Call Control-style area-code and wildcard filtering.

Built for a Google Pixel 11 Pro Fold (Android 17). Installed by sideloading the APK; not on the Play Store.

## How spam calls get disconnected

There are two different ways to stop an unwanted call, and they behave differently:

| Method | What the caller experiences | Voicemail |
| --- | --- | --- |
| Decline (what the Pixel dialer does) | Rings until declined, then the carrier may route the call to voicemail | Can still get through |
| **Answer and hang up (Esca's default)** | The line connects for a fraction of a second, then goes dead | Never engages, because the call was answered |

When a call matches a block rule, Esca answers it with the microphone muted and
disconnects the moment the line is connected. The call never rings and never reaches
voicemail. The trade-off: the caller learns the number is live, and the call appears in
Recents as an answered call of zero duration.

The app needs two Android roles to do this:

- **Default phone app**: lets it answer and drop calls and show its own in-call screen.
- **Caller ID and spam app**: lets it screen calls before they ring and read the
  carrier's caller verification verdict.

## Install

1. Copy `Esca-2.0.0.apk` to the phone (USB, Drive, or a file transfer app).
2. Open the APK and allow the install when Android asks.
3. Open Esca. Accept the permission prompts.
4. Open **Settings** in the app and tap **Set** next to *Default phone app* and
   *Caller ID and spam app*. Confirm both prompts. In each system dialog, select Esca
   before tapping **Set as default**.
5. Recommended: open Android Settings, Apps, Esca, Battery, and set it to **Unrestricted**, so
   the system never defers an incoming spam call.

If Android refuses to make Esca the default phone app and mentions special permissions,
the app has been side-loaded and Android is holding it back. Open Android Settings, Apps,
Esca, tap the three-dot menu and choose **Allow restricted settings**, then try again.
This block does not apply to apps installed over USB with `adb install`.

To return to the Pixel dialer, change the default phone app back in Android Settings.

## Rules

The **Settings** tab has three tabs of its own: **Settings** (SIM for calls, then About),
**Block rules** (spam protection) and **Permissions**.

- **Spam protection**: master switch.
- **Block private and unknown numbers**: callers that hide or have no number.
- **Block unverified callers**: callers not in contacts whose number has no valid
  STIR/SHAKEN verification. Off by default. Legitimate businesses with older phone systems
  often fail verification.
- **Allowlist mode**: only contacts, allow rules and allow-listed numbers ring.
  Everything else is blocked.
- **When a call is blocked**: answer and hang up (default) or decline.

### Patterns

| Pattern | Matches |
| --- | --- |
| `616` | Any number in area code 616 |
| `6165551234` | That number only |
| `616???1234` | Any number in 616 ending in 1234 |
| `800*` | Any toll-free number starting 800 |
| `*1234` | Any number ending in 1234 |
| `+1 (616) 555-1234` | Formatting is ignored; same as `6165551234` |

`*` means any run of digits and `?` means exactly one digit. Short patterns match on prefix.
A pattern that fixes ten or more positions matches the whole number exactly.

Order of precedence, highest first:

1. Saved contacts always ring.
2. An allow rule overrides any block rule.
3. A block rule decides for its number.
4. Allowlist mode blocks everything else.
5. The unverified-caller rule.
6. Everything else rings.

Use **Test a number** at the bottom of the Block rules tab in Settings to check what a rule does
before relying on it. It treats the number as a caller not in your contacts.

## STIR/SHAKEN

STIR/SHAKEN is the carrier standard for proving a caller number is genuine. The carrier
attaches a verdict to each call and Android passes it to the app that holds the caller ID
and spam role. Esca does not perform the verification itself. It shows the verdict on the
in-call screen and lets the unverified-caller rule act on it.

| Verdict | Meaning |
| --- | --- |
| Verified | The carrier confirmed the number is genuine |
| Not verified | The carrier could not verify it; most calls are in this state today |
| Failed verification | The number is possibly spoofed |

## Privacy

Esca requests no Internet permission. Rules run on the phone and call data never leaves it.
Blocked-call records are stored in the app's private database on the phone only.

## Contacts tab

The app has three tabs: Contacts, Keypad and Settings. The Contacts tab has three tabs of
its own at the top of the page:

- **Favorites**: contacts starred in the Contacts app. Tap a name to call; a contact with more
  than one number asks which one to use.
- **Recents**: the last 7 days of calls, from the system call log merged with Esca's own
  blocked-call log. The All, Blocked, Missed and Contacts filters narrow this list; Contacts
  shows calls from people in the contacts. Blocked calls show the rule that caught them. Tap a
  call for one-tap actions: call back, block number, mark as spam, always allow, remove the
  blocking rule, copy number.
- **All contacts**: everyone with a phone number.

## Keypad
- **Paste:** the keypad's Paste button, or a long-press on the number field, takes the phone
  number out of whatever is on the clipboard. Letters, brackets and spaces are dropped.

## Calls

- **In-call buttons:** Mute, Keypad and Speaker are large round buttons with a caption under each.
  The one in use is shown at full brightness.
- **Blocked call during a call:** dropping a spam call mutes the microphone only for that
  moment. The mute state and the speaker or headset route you had before are put back.
- **Call waiting:** a second incoming call appears as a row with Answer and Decline. Answering
  it puts the first call on hold.
- **Second call and three-way call:** tap **Add call** during a call, dial the second number and
  press Call. The first call is put on hold when the second connects. **Swap** switches which
  call is active, **Merge** joins both into a three-way call, and **End** on a row hangs up only
  that call. Whether the calls join is up to the carrier; if the network does not join them,
  the screen says so.
- **Look:** the whole app uses the Zima Flow theme: a deep teal gradient, glass panels and a
  single cyan accent. It is a dark theme at all times and does not follow the phone's wallpaper
  colours.
- **Incoming calls as popups:** under Settings, Settings, Calls, turn on **Incoming calls as
  popups**. A call then arrives as a banner at the top of the screen with Answer and Decline
  instead of taking the screen over. The phone still rings. Tapping the banner opens the call
  screen.
- **Recording a call:** during a call, tap **Record**. A red line shows how long the call has been
  recording and the button becomes **Stop**. Tap it again, or hang up, to save the recording. The
  first time, the phone asks for the microphone and shows a reminder to tell the other person.
  Recordings are listed under Settings, Settings, Call recordings, where they can be played and
  deleted, and saved in Recordings / Esca in the Files app.
- **Back to the call:** while a call is going, a bar at the top of the Contacts, Keypad and
  Settings pages reads "On call with" and has **Return to call**. The phone's Back button also
  returns to the call instead of leaving the app.
- **Hold:** with one call, **Hold** puts it on hold and changes to **Resume**.
- **Three-way calls:** with two calls, **Merge** appears when the network supports a conference
  and joins both calls into one.
- **Two SIMs:** when two SIMs are active, the keypad has a **Call with** dropdown above the
  keys. Pick a SIM there and every call the app places uses it: from the keypad, favorites and
  the contacts list. The same choice can be changed under Settings, SIM for calls. With one SIM
  the dropdown is hidden. Incoming calls show the line they arrived on.

  Each line is named by its phone number. Reading it needs the phone permission group the app
  already holds; a line whose number the SIM does not store is shown as "SIM 1" or "SIM 2" with
  the carrier.

## Limitations

- No visual voicemail or reverse lookup. Call screening is local rules only; there is no cloud
  spam database.
- "Answer and hang up" connects the line for a fraction of a second with the microphone muted.
- A carrier can choose to ignore an answered call's hang-up and still offer voicemail. Test with
  a known spam number, or with a second phone calling you while listed as blocked.

## Build

The source is a plain Android project with no Android Studio project files needed.

```sh
./build.sh
```

Output: `app/build/outputs/apk/release/app-release.apk`

The release APK is signed with `keystore/pdialer-release.jks`. Keep that file and
`keystore.properties`: a later build signed with a different key cannot be installed over
the existing app. Both are listed in `.gitignore`.

Toolchain used: Android Gradle Plugin 9.1.1, Gradle 9.4, JDK 17, SDK platform 37 (Android 17).
`gradle.properties` pins Gradle's Java to Homebrew's `openjdk@17`.

Tested on an Android 17 (API 37) emulator: first-run permissions, every tab, rule creation,
granting both roles through the system dialogs, a blocked call being answered and dropped, an
allowed call being answered and hung up, a second call putting the first on hold, Swap, ending
one of two calls, an outgoing call from the keypad, Hold and Resume, Add call opening the
keypad during a call and a second call placing the first on hold, the Contacts page tabs and
its filters, calling a favorite and a contact with two
numbers, pasting a copied number into the keypad, the mute button on the in-call screen, the
7-day limit on recent calls, the Blocked filter, the Show all contacts button, and spam
protection shown at the top of Settings.

Not tested, because the emulator has one SIM and a limited simulated network: merging two
calls into a conference, an incoming call arriving during another call, choosing between
two SIMs (including the Call with dropdown, which only appears with two SIMs), and the mute state and speaker route being put back after a blocked call arrives
during a call (only the case of a blocked call on its own was run). Nothing has been tested on a
physical phone or a real carrier network.

## Layout

```
app/src/main/java/com/pdialer/android/
  core/      Rules engine, number normalisation, wildcard patterns (pure Kotlin, unit tested)
  call/      Call screening service, in-call service, ringer, notifications, roles
  data/      Settings (SharedPreferences) and rules plus blocked-call log (SQLite)
  incall/    In-call screen
  ui/        Contacts and recents list, keypad, settings with spam protection
app/src/test/  Unit tests for the rules engine
```
