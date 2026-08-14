# Backlog

## Before finalisation: rotate signing signature

The current release keystore/signing signature is kept temporarily so GitHub-built APKs remain installable as updates on existing devices.

Before the app is treated as final/public:

1. Create a new private release keystore outside the repository.
2. Remove the old tracked keystore from Git history or move to a fresh repository if history rewrite is too risky.
3. Move release signing to local/CI secrets only.
4. Publish a clear migration plan, because Android treats a changed signing key as a different update trust chain.

## UI and protocol follow-ups

- App icons: design a protocol for the child app to send compressed app icons or icon hashes to parent devices.
- Parent-to-parent sync: implement real multi-parent command/status mirroring after the child storage model supports multiple parent keys.
- Remote multi-parent removal authorization, supervisor handshake, and offline challenge recovery.

## Done in v1.0.7

- **Child Launcher Desktop Defaults & Grid Customization**: Filtered first-run default desktop apps to only Browser, Pictures, Calls, and Camera. Added grid reordering actions (`◀ Move left`, `▶ Move right`, `🔢 Change position in grid`). Centered desktop clock to big time and small date. Bottom floating dock respects window insets for on-screen OS navigation buttons with theme-aware translucency.
- **Chat System Overhaul & Deduplication**: Unified child and parent stored text representations to prevent duplicated messages. Added 3-dot menu with `Delete recent message` and `Clear entire chat history`. Replaced generic child label with device icon and custom device nickname. Added delivery mode chip beside quick preset phrases. Added persistent notification banner directly under the header with a red outline for pending requests.
- **Child Settings Redesign & Persistent Session Unlock**: Organized Child Settings into cards (Connection & Status, Permissions, Controls, Danger Zone). Added `childSettingsSessionUnlocked` to maintain unlock state across sub-screens and menu clicks during the active settings session.
- **Edit Child Device Screen Instant Auto-Save & Direct Removal**: Added real-time text and icon save listeners; replaced "Repair" button with direct "Remove Device" confirmation modal; removed manual "Save" button.
- **Timeout & App Lock Hourglass Screen**: Configured `AttentionActivity` to display the hourglass (`⌛`) icon and accurate countdown timers for both device timeouts and individual app timeouts.

## Done in v1.0.6

- **Tablet Control Regain on Minimize / Launcher Button**: Added active lock check on `ChildLauncherActivity.onResume()` and `onWindowFocusChanged()` to immediately recover the fullscreen lock screen when minimized.
- **Launcher Execution Gating**: Added active lock check to `ChildLauncherActivity.openApp()` so unapproved apps cannot be opened while locked.
- **Pop-Up & Floating Window Detection & Dismissal**: Configured `flagRetrieveInteractiveWindows` and `canRetrieveWindowContent` in `accessibility_service.xml`. Updated `BlockAccessibilityService` to inspect all interactive windows and dismiss pop-up / floating / multi-window apps during active locks or app blocks.
- **Instant Refocus Timing**: Optimized `AttentionActivity` refocus delays down to 50ms.

## Done in v1.0.5

- **Unlinked / Reset Child State Handling**: Broadcasts unlinking packet on child settings reset and detects unlinked broadcasts on parent, preventing ghost active child status.
- **Dashboard Reset/Unlink Warning & Actions**: Renders an alert panel on the parent device card with direct `Pair Again` and `Remove Device` buttons when the child is unlinked or reset.
- **Streamlined Recovery Screen**: Provides clear options to re-pair or remove unlinked devices from the parent app.

## Done in v1.0.4

- **Child Discovery Deduplication**: Automatically deduplicates child discovery broadcasts by IP; calls `pairDiscoveredContainer.removeAllViews()` on redraw to eliminate duplicate device cards.
- **Removed Manual IP/Code Pairing**: Streamlined the pairing screen by removing manual text input boxes; pairing is now handled through Wi-Fi discovery radar and direct QR scanning.
- **Direct Connect Flow**: Clicking "Connect" on discovered devices confirms the connection and triggers encrypted pairing handshake reliably.

## Done in v1.0.3

- **Connection Step Gate Enforcement**: Prevented moving to permissions before pairing completes; pairing must be successfully confirmed before Step 3 (Permissions & Access) opens.
- **Removed Unprompted Permission Prompts**: Eliminated startup and background permission popups in `onCreate` and `showChild`; permissions are only asked when actively on Step 3.
- **Automatic Permission Focus Recheck**: On `onResume` and `onRequestPermissionsResult`, the permissions screen automatically re-evaluates all Android permission states and refreshes live checkmarks immediately upon refocusing the app.

## Done in v1.0.2

- **3-Step Setup Guide & First Run Redesign**: Role selection, live Wi-Fi pairing radar / QR scanning, and role-specific OS permission checklist.
- **Dual Launcher Architecture (Transparent Desktop & Light App Drawer)**: Transparent wallpaper desktop with customizable pinned apps and live clock/parent connection widget; swipe-up light App Drawer with instant search, all installed apps, device status header, and long-press pinning actions (`📌 Add to Desktop`, `⭐ Add to Dock`, `ℹ️ App Info`).
- **Chat Engine & Fast Sync**: Structured `ChatStore.Message` parser and deduplication engine eliminating repeating duplicate messages and timestamp parsing bugs; 2.5s live polling loop on parent quick chat.
- **Child Home Screen Fixes**: Fixed vertical label clipping on action tiles, adjusted padding and font metrics, and properly anchored avatar edit badges.
- **Unicode Mojibake Clean-up**: Fixed all corrupted labels, symbols, and emojis across pairing, chat, discovery, and setup screens.
- **Parent & Child Chat Redesign**: Bubble message streams, quick action phrase chips, request integrations, and delivery mode selector.
- **Voice Note & Audio Overhaul**: Modern voice note recording hub with dynamic audio visualizer, playback preview, and seamless chat stream integration.
- **Manage Apps Optimization**: 0ms cached load, in-place app transitions between Restricted and Available without page refreshing.
- **Modern Settings Screen**: Grouped into clean card sections for Appearance & Language, Dashboard Extra Actions, Security & Lock, Background Service, Updates, and Danger Zone.
- **Dynamic Header Titles**: Top bar automatically reflects the active screen (`Settings`, `Edit child device`, `Volume & Sound`, `Devices`, `Blocked Apps`, etc.).
- **Extra Action Slot Enhancements**: Real-time mute/unmute toggling with live icon switching and instant toast feedback.

## Done in v0.9.3: usage-time accuracy foundation

The dashboard/device card now reports daily active app time from the child usage response instead of an older unlock/session timestamp.

Target behavior:

1. Count only foreground time for real child apps.
2. Exclude Parental-Link itself.
3. Exclude time spent on the launcher/home screen.
4. Exclude locked/attention/permission/setup screens.
5. Show the corrected daily active time on the dashboard device card.
6. Add the missing timer/active-time indicator back into the device card.
7. Keep app-level usage sorted from the same corrected source, so dashboard totals and per-app rows agree.

Implementation notes:

- Prefer UsageStats foreground intervals where available.
- Keep a fallback path for devices where Usage Access is missing, but report that state clearly instead of showing misleading totals.
- Treat launcher packages as non-usage time. If Parental-Link becomes the launcher, exclude both the Parental-Link package and any configured home packages.

## Launcher mode

Add an optional child launcher mode where Parental-Link can be selected as the device Home app.

Target behavior:

1. The child app can register a launcher/home activity.
2. Parent can enable "Use Parental-Link as child launcher" from device settings.
3. Child home shows only allowed apps by default.
4. Existing usage/accessibility blocking remains as backup if an app opens outside the launcher.
5. Advanced kiosk/device-owner lock task mode remains a later stronger option, not required for the first launcher release.

Launcher UI:

1. Desktop/home screen with app icons.
2. App drawer with two display modes:
   - Icon grid.
   - List with icon, name, and usage.
3. Sorting options:
   - Name.
   - Usage.
   - Type/category.
4. Group apps by type/category where possible:
   - Games.
   - Education.
   - Video.
   - Social.
   - Browser.
   - Tools.
   - Unknown/Other.
5. Desktop shortcuts:
   - Parental-Link settings icon.
   - Chat icon.
   - Ask parent/request icon.
6. Parent controls:
   - Choose visible apps.
   - Choose pinned desktop apps.
   - Choose default drawer style.
   - Hide apps by category.
   - Optionally show daily usage next to app names.
7. Later: add profile-related launcher screens for homework, bedtime, travel, free time, and focus desktop modes.

Suggestions to evaluate:

- Add a "Focus desktop" profile that only shows parent-approved apps for homework/sleep/travel modes.
- Add visual app groups as folders, generated automatically from category but editable by parent.
- Add a "recently used" row only when allowed by parent.
- Add a safe search/browser section later, separate from launcher basics.
- Add a clear escape path for parent unlock/settings, protected by master password/biometrics.
