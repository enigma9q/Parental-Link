# Parental-Link

Parental-Link is a local Wi-Fi Android supervision app for parent and child devices on the same network. The app is 100% Java-native and optimized for responsiveness, clean aesthetics, and secure local device supervision.

## Current Version

`1.0.12`

## Unreleased beta • protocol 10

Use the same branch build on all phones and tablets. Start with clean app data and enroll each device again. Keep device clocks automatic. Pair only on a trusted local network. The primary pairing code travels over the local connection, so initial pairing still assumes a trusted network.

### Primary parent

1. Choose Parent → Primary parent. Scan the child's QR inside the app or select the discovered tablet and enter the six digits displayed on it.
2. Set a PIN for this phone and a different PIN for the child's settings. Save these independently.
3. To change only the phone PIN, use Settings → Change parent PIN. To change a tablet PIN, use Manage devices → Manage parent → select the child. The tablet must confirm the change.

### Second parent

1. Choose Parent → Join as second parent on the second phone.
2. On the primary phone, open Manage devices → Manage parent, authenticate and select a child. Choose Scan second parent's phone.
3. Compare the phone ID on both screens. Assign a name, approve and confirm with the primary PIN.
4. Scan the returned approval QR with the second phone. Confirm the child and set a local PIN. The child must be online and confirm activation. The five-minute request expires if you wait too long.
5. For another child use Join another child and repeat. Each tablet has its own access record. Verify the name on the primary phone after a status refresh.

The second phone can supervise independently. Only the primary phone can enroll or revoke another parent, set child PINs or generate emergency codes. Replacement takes effect upon activation. Revocation is per child and requires a live confirmation. A timeout means the result is unknown. Retry and check the tablet before relying on revocation.

### Device test checklist

- Pair two tablets. Switch the active child, refresh and check independent status.
- Cancel an invitation and let another expire. Existing access should remain unchanged.
- Enroll and restart the second phone. Confirm its identity persists and commands work while the primary is offline.
- Change the phone PIN offline and verify the child settings PIN remains unchanged.
- Revoke access to only one tablet and verify that the other still responds.
- Confirm the one-time unlock code works once and expires in five minutes.

## Current Focus

- Local encrypted parent-child Wi-Fi command flow.
- Child-side unlock, timeout, quick messages, app blocking, and permission workflows.
- Dynamic screen time limits and device policy management.
- Anti-tamper device administrator and accessibility service protections.

## Android beta builds

Each main push builds from source, runs release unit tests and uploads a signed APK with a SHA-256 checksum under Actions. Pull requests and refactor branches only compile and test.

To release, increase both versionName (X.Y.Z) and versionCode in app/build.gradle in one push to main. The app reads BuildConfig.VERSION_NAME. After verification, GitHub creates the version tag and publishes the APK and checksum. To retry from main use Actions → Android beta → Run workflow → Publish. Existing releases are never replaced.

The new beta signing identity requires a clean installation over builds signed with the retired test key. Uninstalling clears local settings and pairings. Debug builds use the standard local debug key.

The signing job reads ANDROID_BETA_PKCS8_BASE64 from Actions secrets and checks the public key fingerprint. Keep the certificate fields fixed. Losing the secret without a backup requires another clean install. Never commit signing material.
