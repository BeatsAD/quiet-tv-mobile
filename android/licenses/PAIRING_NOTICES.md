# Pairing and TLS components

LibADB Android 3.1.1, MuntashirAkon and contributors, includes BSD-3-Clause code by Cameron Gutman (2013).
For the dual-licensed portions this application selects Apache-2.0. The BSD and Apache texts are included alongside this notice.
Source: https://github.com/MuntashirAkon/libadb-android/tree/c849886ebc6d48e7b46d967e78a6bb65c90c3b74

MobilePairingContext.java is adapted from that fixed version's PairingConnectionCtx.java. Changes: remove peer GUID logging; validate AOSP server peer type 1; tolerate cancellation before streams exist; clear derived pairing-password buffers. The original library remains unmodified and supplies the cryptographic helpers. This selection does not change the license of the application's own code.

SPAKE2 Android 2.2.1 uses LGPL-3.0; LGPL-3.0 and GPL-3.0 texts are included. Corresponding source:
https://github.com/MuntashirAkon/spake2-java/tree/7615ddd680b990e14513ebb66eac4cb0dbf82464
No SPAKE2 library changes are made. The independent application Gradle project, pinned dependency coordinates and build instructions are supplied with this local development delivery so this component can be rebuilt and relinked. Preserve these materials and notices when redistributing a binary.

Conscrypt Android 2.7.0: https://github.com/google/conscrypt/tree/2.7.0
Bouncy Castle 1.86: https://github.com/bcgit/bc-java/tree/r1rv86
Their license and bundled-component notices are included in this directory. Providers are used only by the ADB/TLS implementation and are not installed as global HTTPS trust providers.

AOSP pairing types and protocol reference:
https://android.googlesource.com/platform/system/core/+/d179cbc/adb/pairing_connection/include/adb/pairing/pairing_connection.h

All files in android/licenses are packaged as APK assets.
