# Third-party sources and provenance

## Upstream project

DisableAudioFocus by auag0, MIT License, commit `66a2f4078d89816f15319a49c06813cb09ea9af8`. Original copyright and license are retained in LICENSE. This is a new package and rewrite, not an upstream-signed update.

## Google AndroidX UI

AndroidX / Jetpack Compose Material3, Apache-2.0. Official repository: https://github.com/androidx/androidx . Material3 1.5.0, Compose UI/Foundation 1.12.0. AndroidX graphics-path native library may be packaged by the UI dependency; it is not a custom audio DSP/HAL component. Embedded license metadata from dependencies is not deliberately stripped.

## libxposed

Official API/service/interface 102.0.0, Apache-2.0. Sources https://github.com/libxposed/api and https://github.com/libxposed/service . AAR/POM inputs are vendored under vendor/maven. API is compileOnly and must not be defined in final DEX; service and interface are runtime dependencies.

Pinned AAR SHA-256:

- api: `423484a6e1807e7a423c4b88fcd8176d104318259d91791877fed88fe91479d0`
- service: `a665e4af4638924047f5d5cb610553e15bc2c0ea2ce64a27afb6dee257ff014c`
- interface: `4e0b76d6050be1d3dc0d35525180ad7d9b60a47fd8d8fe1d18c2bdc840be9ddb`

## Tests only

Android-derived org.json, artifact `com.vaadin.external.google:android-json:0.0.20131108.vaadin1`, Apache-2.0. Exact source URL and checksum in tests/lib/provenance.txt. Only used for JDK tests; not an Android application dependency.

AOSP framework source snapshots under tests/aosp are Apache-2.0; original copyright/license headers and exact source URLs are preserved where full source was saved. These are test/research inputs and are not packaged into APKs.

Kotlin / kotlinx.coroutines: JetBrains, Apache-2.0. Gradle wrapper: Gradle, Apache-2.0. Maven POM and bundled notices remain authoritative for their individual artifacts.

The ViPER repositories are studied in docs/en/DSP_COMPATIBILITY.md (and docs/zh/DSP_COMPATIBILITY.md); their implementations are not copied into this app and no ViPER native binary is bundled.
