# Parental-Link

Parental-Link is a local Wi-Fi Android supervision app for parent and child devices on the same network. The app is 100% Java-native and optimized for responsiveness, clean aesthetics, and secure local device supervision.

## Current Version

`1.0.12`

### What's New in v1.0.12:
- **Redesigned 2nd Parent Trust & Fingerprint Security Verification**:
  - Primary parent invite QR code bundles shared symmetric AES encryption keys for all child devices, the master password, and registers a unique 2nd parent cryptographic fingerprint.
  - Child devices log interactions from non-primary parent senders and report `SECOND_PARENT_FINGERPRINT` in status heartbeats to the primary parent.
  - If a child reports an unrecognized/unauthorized parent fingerprint, the app triggers a **persistent ongoing security notification** (`🚨 Unauthorized Parent Detected`) and a red alert banner in the Device Hub and Dashboard. The alert cannot be dismissed until the compromised child device is removed and re-added with fresh encryption keys.
- **Master Password Synchronization Gate**:
  - Enforced that the master password can only be modified when **all supervised child devices are online** if a 2nd parent is active, guaranteeing atomic credential rotation across all family devices.
- **Home Screen Lag & Performance Optimization**:
  - Eliminated the recursive sync re-render loop on the Device Hub screen.
  - Implemented debounced background synchronization (minimum 8s interval) for smooth, lag-free UI navigation without network flooding.
- **Blue Theme Icon & GUI Harmonization**:
  - Unified all menu icons, back navigation buttons, and touch targets to match the refined blue theme design system.

### What's New in v1.0.11:
- **App Icons Transfer & Caching Layer**: Real-time streaming and memory/disk caching for native app icons.
- **Multi-Parent Supervision & State Mirroring**: Direct key serialization in 2nd parent invites.
- **Emergency Offline Challenge Recovery**: Daily time-based 6-digit challenge code generator for offline child unlock.
- **Modern 3-Step Child Onboarding Flow**: Streamlined Scan & Connect, Permissions Checklist, and Linked confirmation screens.
- **Manage Apps 3-Way Filter**: User, All, and System apps filtering with protection safeguards for critical Android system components.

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
