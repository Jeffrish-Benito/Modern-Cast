# Modern Cast 8.0
Two Android apps in Kotlin: `phone/` (Jetpack Compose) and `tv/` (Compose + Media3 ExoPlayer). `shared/` is used by both.

Build: push to GitHub. The "Build APKs" workflow needs the secrets `KEYSTORE_B64` and `KEYSTORE_PASS`.
Locally: JDK 17, Android SDK 35, Gradle 8.10.2, then `gradle assembleRelease`.
