# YHWH Health

## Agent workshop

From Walk, choose **Connect agent** to preview a local example or use ChatGPT.
**My tools** opens your saved cards directly. Tap **Done** to return to Walk.
For example, ask “Put my history above today’s steps, make the accents teal,
and call the connected button My agent with a smaller Talk to ChatGPT subtitle.”
Or ask for a seven-day walking dashboard, a personal checklist or an interactive
scorekeeper. If you choose **Preview first**, tap **Add to YHWH Health** to keep the result. Under
**My snippets**, edit, disable, reorder or remove an item. **Undo** swaps in
the previous saved set. A default tab change takes effect on a fresh launch.

Choose **Apply with ChatGPT** to add a tool from a description. The app checks the reply before saving it. **Preview first** lets you try the result before installing it. Requests can use credits. A tool can add inputs, buttons, calculations and lists. It can only call actions the app supports. For a file list, choose a folder on your phone. The list stays local.

Open **My snippets** to edit a tool or use **Undo**. **Version history** keeps up to ten previous sets of tools on the device, depending on size and available space. **Export all** saves the current set and its values. Keep that file private. Use **Import** in the same app on another phone to restore it. The export omits older versions and sign-in details.

Connecting is optional. Sign in through your browser on an eligible plan, then
return to the app. The app sends your explicit request, capability descriptions
and any definition you ask to revise to OpenAI. Keep personal readings out of
that text. Plan limits apply. The workshop links to ChatGPT usage settings.
You choose whether to enable paid credits in ChatGPT and whether to retry.

The local tool renderer can use today’s phone count, daily goal, estimated
distance, seven-day totals and latest completed sleep duration. These values,
personal notes, lists and activity records stay on the device. The workshop
does not read Health Connect. Navigation buttons can open a page or the settings
editor. Plugins cannot directly access sensors, change health records or send messages. The Android app retains control of every native action.

**Export all** creates a separate unencrypted, private JSON file containing
definitions and local tool state, which may include your entries and calculated
values. Keep it private. On another device use **Import** and review before
replacing your existing tools. This is independent of the Walk backup, and
ChatGPT sign-in must be completed separately.

With playwright-core installed and CHROME_PATH set, run
`node tests/workshop.cjs` for simulated account, dashboard, privacy, recovery
and persistence checks.

**Walk** shows the local phone count, goal and estimated distance. Tap today or
any of the seven bars for hourly history. Tap **View step history** for daily
totals. Use the date picker, swipe between periods, or switch between day,
week, month, 13 weeks, year and all recorded months. Tap a bar for its count
and drill down. Pinch or use + and − to zoom. Drag the enlarged graph left
or right. On a day, tap an hour to inspect individual minutes. The list
underneath gives the values without requiring a precise tap. **Share** opens
Android’s chooser with the visible summary.

**Step settings** sets the daily goal (initially 6,000), units, step length
(initially 75 cm), optional estimated kcal per 1,000 steps and walk alerts.
Daily averages use recorded days only. Goal comparisons use the current target.
**Pause** stops the local counter until **Resume**, including across reboots.
A home screen widget shows today’s phone count and progress.

**Big Dark Terror** keeps the original sleep detector and full session list.
Enable automatic sleep detection on a phone with Google Play services. Open
**Sleep chart** for zoomable sleep history, or **Overlay** for one day or
seven aligned days. Purple marks estimated sleep, green marks minutes with
steps, and gray means neither signal was recorded. Gray cannot distinguish
inactivity from a phone that was left behind. Sleep estimates can be
incomplete and usually arrive after waking. Overlapping estimates count once,
split at local midnight. The chart shows both hours when clocks turn back.
The app no longer discards sessions after the first 90. Diet is unchanged.

## Data and alerts

The phone needs a step counter or detector and physical activity access.
Android can batch steps. Each batch goes to its reported minute, even if
delivered later. Older daily totals have no minute breakdown. The ongoing
Android tracking notification is silent. A walking alert needs at least 60
steps in a two-minute window spanning at least 45 seconds with gaps of at most
45 seconds. The finish summary follows three minutes without a step. Android
can delay it during sleep. There are no repeated idle or mid-walk messages.

On Android 14 and newer, tap **Source** in step history for optional,
read-only Health Connect steps from a phone or watch app. The initial view
covers 30 days. Older history and individual source apps depend on the
device and permissions. The selected source replaces the local counts in
History only. It never adds them to the phone total or generates alerts.
Connected readings stay in memory. Local step minutes and sleep stay on
the phone.

## Import and export

Choose **Walk → Import / export** to back up local steps and sleep to a
private JSON file, or inspect and merge one. Repeating an import keeps the
larger count in each overlapping minute and preserves each daily total as a
minimum. Sleep sessions are keyed by their end time. Restoring one does not
enable tracking. Backups omit Diet, permissions, settings, and Health Connect.

The format is `yhwh-health/1`. Each entry in `steps` has a local ISO `date`,
a `total` and a `minutes` array of triples containing Unix minutes, step
count and how many of those steps have estimated times. An empty minutes
array is valid for older daily totals. Each item in `sleep` has ISO 8601
`start` and `end` timestamps with UTC offsets and an `incomplete` flag.
Amber marks reconstructed times. These never create walking alerts or
detected walk intervals.

## Installation

The managed YHWH Health APK has a separate package and signing identity
from the original locally signed debug app. It installs alongside version
1.x. Keep that app installed if you need its private history. The new app
offers a shortcut to manage the older app in Android settings. To update a
local development installation in place, build without `-PmanagedApk` using
its original debug signing key. This retains the previous daily totals and
saved sleep sessions. The managed build uses `-PmanagedApk assembleRelease`
and is signed separately by the Android publisher.

## Build

Run `make build` with JDK 21 and Android SDK platform 36. On NixOS,
the supplied `shell.nix` can provide both. Run `make check` for the tests.
Use `make install` to install the APK to `~/.local/share` and add the
`yhwh-health` command to `~/.local/bin`. `make device` installs the debug
APK on an adb-connected Android 8.0 or newer device. Use `make uninstall`
to remove the host command and its APK.

The build clones the El source into `src/yhwh-el` for its brand image
and copy. Set `EL_SOURCE` to use an existing checkout.

Run `make apk-publish` (or `make publish-apk`) to build and publish the debug
APK to the YHWH Android download page. Authenticate Wrangler to the site's
Cloudflare account first. The target uses sibling `yhwh` and `the-third-mountain`
checkouts or clones them into `src/`. Set `APK_PUBLISHER_SOURCE` to use another
`yhwh` checkout. Publish with the same Android debug signing key so
existing dogfood installs can update in place.

## Backdrop

The built-in ImageGen tool created the
[desert-night backdrop](src/main/res/drawable-nodpi/night_walk.webp) from this prompt.

> Create a portrait 4:5 photographic background for a minimalist walking app. A quiet path winds through a rocky desert in the southern Levant at night, with layered mountain silhouettes and a soft Milky Way fading into ink-purple sky. Keep the top third very dark and quiet for white text. Set the horizon low, with subdued lilac highlights on the stone and the path legible near the bottom. Realistic night photography, restrained contrast, subtle grain. No people, lettering, symbols, or UI.

## Tools from chat

A tool can include a JavaScript function body in a `plugin` block. It gets a copy of its own saved data and the current event. It returns rows for the app to draw. Running code in a short-lived worker keeps it away from the page, Android bridge and account credentials. The app checks the first view before saving. Bad code leaves the old tool in place. Changes to app settings go through the app's own checks.

Choose a tool's location button to request approximate location, or its file button to pick a text file to read or save. Sharing opens the system chooser. Only use tools you trust with the data you give them. Use history to restore older tools. Restoring a tool cannot take back a file sent or saved outside the app. Adding a new Android capability that the app does not yet expose requires a new build.
