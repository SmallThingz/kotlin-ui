# Focused host qualification

From the checkout root on Linux, use Python 3, JDK 21 and Gradle 9.7.1 on PATH.
The official Gradle bin zip SHA-256 is acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a.
Use a trusted local Gradle home and keep it across invocations.

Follow the [workflow](../qualify.md) for commands and required guards.

Only warm resolves online from Maven Central and Google Maven. The other modes
use Gradle offline and local Robolectric instrumented jars. This does not
sandbox arbitrary test code. Missing artifacts require warm. Investigate
checksum errors before changing any locks. Dependency versions and SHA-256
metadata are committed alongside this standalone build.

The six relative paths in sources.txt define one Kotlin 2.3.0 JVM compilation
unit (including tests). The list selector covers pending positions with JUnit,
swipe covers notice dismissal on Robolectric 4.16.1 API 35, and all selects both.
Android-all 15 supplies the compile classpath. Robolectric also needs its
API 36 framework for resource handling. No Android SDK, app, or device is used.
This does not qualify Android packaging, the full library or any application.

Use the command exit code and the printed build/receipts/<input hash>/<mode>/
status.json together. Paths are relative to scripts/host. Reports reference
content-addressed logs and XML. Gradle may reuse prior successful outputs
(UP-TO-DATE in logs). A failed combined task does not award either suite a
pass. Copy receipts before cleaning build/. Keep the source tree stable
during execution. To expand coverage, review sources.txt and selectors in
run.py together and check the test SDK and resource needs.
