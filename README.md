# GlassUI

Look iOS / Liquid Glass pour Samsung One UI (Android 13+) : Control Center, centre de notifications,
Dynamic Island, bannières en verre, volume iOS, StandBy, widgets, fond d'écran animé (Sphères / Liquide)
et écran verrouillé entièrement personnalisable (photo, polices, verre liquide, style iOS 26).

## Installer
Télécharge `GlassUI.apk` dans la [dernière release](../../releases/latest) et installe-le.
Ensuite l'appli se met à jour toute seule (GlassUI › Mises à jour) : réglages et permissions sont gardés.

## Publier une version
1. Augmente `versionCode` / `versionName` dans `app/build.gradle.kts`, écris `release-notes.md`.
2. Push sur `main` : GitHub Actions compile, signe et publie la release `v<versionCode>`.

Secrets requis : `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
La clé de signature n'est jamais dans le dépôt.
