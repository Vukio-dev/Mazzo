# Build Mazzo with Kotlin Multiplatform and Compose Multiplatform

Mazzo's logic and screens are written once in Kotlin for Android and iPhone. Android ships first and is what the current players use; an iPhone version matters only if the app goes public. Expo is the easier path to an iPhone from Linux, but no candidate stack was already familiar, and Kotlin and Compose are also practice for a later native Android project for smart glasses.

## Considered Options

- **React Native with Expo**: live reload from Linux to a real iPhone, but no Kotlin practice.
- **Flutter**: second best without a Mac, and no Kotlin practice either.
- **Kotlin Multiplatform with SwiftUI screens on iPhone**: a second language, and every screen built twice.
- **Android-only Kotlin**: the simplest start, but iPhone would later need a migration.

## Consequences

- Without a Mac there is no supported live reload on an iPhone, and problems that appear only there are slow to fix.
- Camera, text recognition and Google sign-in need code per platform. The rest is shared, so shared code can only use libraries that support iPhone.
- GitHub Actions compiles the iPhone version from the start to catch incompatible libraries early. This is free only while the repo is public.
