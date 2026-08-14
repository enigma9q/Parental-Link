# Parental-Link

Parental-Link is a local Wi-Fi Android supervision app for parent and child devices on the same network. The app is 100% Java-native and optimized for responsiveness, clean aesthetics, and secure local device supervision.

## Current Version

`1.0.7`

### What's New in v1.0.7:
- **Child Launcher Desktop Defaults & Grid Reordering**:
  - Default desktop apps on first run strictly limited to core essentials (Browser, Pictures/Gallery, Calls/Phone, Camera).
  - Users can easily customize and reorder pinned apps on the desktop grid (`◀ Move left`, `▶ Move right`, `🔢 Change position in grid`, `⭐ Add/Remove dock`, `❌ Remove from desktop`).
  - Desktop clock refined to a centered large time and clean date widget without status/avatar badges (drawer retains full device status widget).
  - Bottom floating dock respects system window insets (never obstructed by on-screen OS navigation buttons) with theme-adaptive translucency.
- **Chat System Overhaul & Deduplication**:
  - Eliminated message duplication bug by unifying stored text payloads between child notifications, parent chat, and background status syncing.
  - Added 3-dot options menu to chat header with `Delete recent message` and `Clear entire chat history`.
  - Chat bubbles from the child now display the child's device icon and custom name instead of generic "Child".
  - Delivery mode selector placed conveniently beside quick phrase chips with a local popup menu (`Banner 5m`, `Full Screen`, `Lock Device`).
  - Persistent notification banner appears directly under the chat header with a red outline when an unlock request is pending (`Grant 15m` / `Dismiss`).
  - Auto-scrolls to the bottom on open and upon receiving incoming messages.
  - High-priority heads-up notifications fire reliably on the child device for full-screen chat alerts.
- **Child Settings Redesign & Persistent Session Unlock**:
  - Redesigned Child Settings into organized, modern cards (Connection & Status, Android Permissions, Controls & Management, Danger Zone).
  - Unlocking Child Settings persists across sub-screens and menu clicks during the active settings session without repeatedly re-prompting for the master password.
- **Edit Child Device Screen Instant Auto-Save & Direct Removal**:
  - Instant auto-saving when editing device name or selecting an icon; removed redundant "Save" button.
  - Replaced "Repair" button with a direct "Remove Device" action with a simple one-step confirmation modal.
- **Timeout & App Lock Hourglass Screen**:
  - App and device timeouts feature the hourglass icon (`⌛`) and live countdown timer for both global lock and individual app blocks.

## Current Focus

- Local encrypted parent-child Wi-Fi command flow.
- Child-side unlock, timeout, quick messages, app blocking, and permission workflows.
- Dynamic screen time limits and device policy management.
- Anti-tamper device administrator and accessibility service protections.

## Release Flow

Releases are produced from version tags such as:

```text
v1.0.6
```

When a version tag is pushed, GitHub Actions builds the release APK and publishes it to the matching GitHub release.

## Notes Before Final Release

See `BACKLOG.md` before treating this app as final. The signing key is currently the tracked test key so current test devices can receive direct updates; rotate to private keystore before public distribution.
