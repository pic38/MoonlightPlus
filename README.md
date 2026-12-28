# MoonlightPlus

*[Version française plus bas](#français)*

MoonlightPlus is a personal fork of [Moonlight for Android](https://github.com/moonlight-stream/moonlight-android),
the open source client for [Sunshine](https://github.com/LizardByte/Sunshine) and NVIDIA GameStream.

It is made for using a desktop PC from a phone, with the touchscreen most of the time, and sometimes with a physical
keyboard or mouse. The goal is to make everyday desktop work, and even CAD software, comfortable on a small screen.

It installs next to the official Moonlight app (application id `com.limelight.plus`), so both can be used.

## Features

### Display
- **Constant zoom** (default): the size of a PC pixel never changes by itself, whether the soft keyboard is open,
  the phone is rotated or the key bar is resized. The view pans to keep the cursor visible.
- **Fill height** mode: the PC screen uses the full height of the phone and follows the cursor, shrinking above
  the soft keyboard. The original **Fit** mode is still available.
- **Pinch to zoom** from the whole PC screen up to x8, with **magnetic levels**: pixel-perfect x1, x2, x3…,
  whole screen and full height, with an optional vibration.
- **Zoom key** in the key bar: tap to cycle whole screen → full height → x1 → x2, long press for the whole screen.
- **Sharp pixels** (default): nearest-neighbour scaling through OpenGL, aligned on whole pixels.
  Smooth scaling is still available.
- **Cursor follow**: the view moves only when the cursor leaves an adjustable central zone, or keeps it centered.
- **Connection kept in the background**: use another app or turn the screen off, then come back to the stream without
  reconnecting. Disconnects after an adjustable delay (10 min by default, 2 min at most on mobile data), or from the
  notification. Requires sharp pixels.
- **Screen orientation** from the phone's sensors, even when auto-rotate is off, and **portrait mode**.
- **Full screen** on or off.

### Mouse and trackpad
- **Trackpad gestures** made for precise work: tap, double tap and hold to drag, long press for right click,
  resting fingers to pick the button, two fingers to scroll, three fingers for the keyboard…
- **Drag without double click**: the click of a tap waits for a possible second tap, so that double tap and drag
  is a plain drag (adjustable delay).
- **Gesture presets**: Classic (default), Moonlight and Resting, plus three fully customizable presets.
- **Pointer speed**: sensitivity, acceleration, and compensation of the zoom level.
- **Local cursor**: a dot (or arrow) drawn on the phone moves instantly, ahead of the host cursor delayed by
  the network.

### Keyboard
- **Always-visible key bar**: Esc, Tab, Ctrl, Alt, Shift, Super, arrows (as a D-pad), Home/End, Page Up/Down,
  F1–F12… on one or two rows, with adjustable size.
- **Sticky modifiers**: one tap for the next key, two taps to lock, three taps to release.
- **Custom shortcuts** (Alt+Tab, Ctrl+C…), one per line in the settings, shown with the ★ key.
- **PC keyboard layout**: text typed on the phone is translated for a QWERTY, AZERTY or QWERTZ host.

### Settings
- **Quick settings during the stream** (⚙ key): display mode, gestures, speed, local cursor, key bar,
  keyboard layout… applied immediately.
- Settings organized in sub-screens, with a **search** field.
- App names always shown in the app grid.

## Download

Download the APK from the [releases page](https://github.com/pic38/MoonlightPlus/releases), or build it yourself (see below).

## Building

Requirements: JDK 17, Android SDK (platform `android-37.0`) and NDK.

```sh
git clone --recursive https://github.com/pic38/MoonlightPlus.git
cd MoonlightPlus
echo "sdk.dir=/path/to/android/sdk" > local.properties
./gradlew assembleNonRootDebug
```

The APK is in `app/build/outputs/apk/nonRoot/debug/`.

## Status

This is a personal project, tested with a Linux host running Sunshine and a single Android phone.
Use it at your own risk. Bug reports are welcome, but there is no support.

## License and credits

MoonlightPlus is licensed under the [GNU GPL v3](LICENSE.txt), like Moonlight.

Moonlight is the work of [Cameron Gutman](https://github.com/cgutman), [Diego Waxemberg](https://github.com/dwaxemberg),
[Aaron Neyer](https://github.com/Aaronneyer), [Andrew Hennessy](https://github.com/yetanothername) and its contributors.
Please don't report MoonlightPlus issues to the Moonlight project.

---

# Français

MoonlightPlus est un fork personnel de [Moonlight pour Android](https://github.com/moonlight-stream/moonlight-android),
le client libre pour [Sunshine](https://github.com/LizardByte/Sunshine) et NVIDIA GameStream.

Il est fait pour utiliser un PC de bureau depuis un téléphone, surtout à l'écran tactile, et parfois avec un clavier
ou une souris physiques. L'objectif : rendre confortable le travail de bureau courant, et même la CAO, sur un petit écran.

Il s'installe à côté de l'application Moonlight officielle (identifiant `com.limelight.plus`) : les deux peuvent cohabiter.

## Fonctionnalités

### Affichage
- **Zoom constant** (par défaut) : la taille d'un pixel du PC ne change jamais d'elle-même, que le clavier soit
  ouvert, le téléphone tourné ou la barre de touches redimensionnée. La vue se décale pour garder le curseur visible.
- Mode **Remplir la hauteur** : l'écran du PC occupe toute la hauteur du téléphone et suit le curseur, en se réduisant
  au-dessus du clavier. Le mode **Adapter** d'origine reste disponible.
- **Zoom par pincement** de l'écran entier jusqu'à x8, avec des **niveaux aimantés** : x1, x2, x3… au pixel près,
  écran entier et hauteur remplie, avec une vibration désactivable.
- **Touche de zoom** dans la barre : un appui alterne écran entier → hauteur remplie → x1 → x2,
  un appui long affiche l'écran entier.
- **Pixels nets** (par défaut) : mise à l'échelle sans lissage via OpenGL, alignée sur les pixels entiers.
  Le lissage reste disponible.
- **Suivi du curseur** : la vue ne bouge que quand le curseur sort d'une zone centrale réglable, ou le garde au centre.
- **Connexion gardée en arrière-plan** : utilisez une autre appli ou éteignez l'écran, puis revenez au stream sans
  reconnexion. Déconnexion après un délai réglable (10 min par défaut, 2 min maximum en données mobiles) ou depuis la
  notification. Nécessite les pixels nets.
- **Orientation** selon les capteurs du téléphone, même avec la rotation automatique désactivée, et **mode portrait**.
- **Plein écran** activable ou non.

### Souris et trackpad
- **Gestes de trackpad** pensés pour le travail précis : tap, double tap maintenu pour glisser, appui long pour
  le clic droit, doigts posés pour choisir le bouton, deux doigts pour défiler, trois doigts pour le clavier…
- **Glisser sans double clic** : le clic d'un tap attend un éventuel deuxième tap, pour que double tap + glisser
  soit un simple glisser (délai réglable).
- **Presets de gestes** : Classique (par défaut), Moonlight et Doigts posés, plus trois presets entièrement personnalisables.
- **Vitesse du pointeur** : sensibilité, accélération, et compensation du niveau de zoom.
- **Curseur local** : un point (ou une flèche) dessiné sur le téléphone bouge instantanément, en avance sur le curseur
  du PC retardé par le réseau.

### Clavier
- **Barre de touches toujours visible** : Échap, Tab, Ctrl, Alt, Maj, Super, flèches (en pavé directionnel),
  Début/Fin, Pg↑/Pg↓, F1–F12… sur une ou deux rangées, à la taille réglable.
- **Modificateurs collants** : un appui pour la touche suivante, deux pour verrouiller, trois pour relâcher.
- **Raccourcis personnalisés** (Alt+Tab, Ctrl+C…), un par ligne dans les paramètres, affichés avec la touche ★.
- **Disposition du clavier du PC** : le texte tapé sur le téléphone est traduit pour un PC en QWERTY, AZERTY ou QWERTZ.

### Paramètres
- **Réglages rapides pendant le stream** (touche ⚙) : mode d'affichage, gestes, vitesse, curseur local,
  barre de touches, disposition du clavier… appliqués immédiatement.
- Paramètres organisés en sous-menus, avec un champ de **recherche**.
- Nom des applications toujours affiché dans la grille.

## Téléchargement

Téléchargez l'APK sur la [page des versions](https://github.com/pic38/MoonlightPlus/releases), ou compilez-le vous-même (voir ci-dessous).

## Compilation

Prérequis : JDK 17, SDK Android (plateforme `android-37.0`) et NDK.

```sh
git clone --recursive https://github.com/pic38/MoonlightPlus.git
cd MoonlightPlus
echo "sdk.dir=/chemin/vers/le/sdk/android" > local.properties
./gradlew assembleNonRootDebug
```

L'APK se trouve dans `app/build/outputs/apk/nonRoot/debug/`.

## État du projet

Projet personnel, testé avec un PC Linux sous Sunshine et un seul téléphone Android. À utiliser à vos risques.
Les signalements de bugs sont les bienvenus, mais aucun support n'est assuré.

## Licence et crédits

MoonlightPlus est distribué sous licence [GNU GPL v3](LICENSE.txt), comme Moonlight.

Moonlight est l'œuvre de [Cameron Gutman](https://github.com/cgutman), [Diego Waxemberg](https://github.com/dwaxemberg),
[Aaron Neyer](https://github.com/Aaronneyer), [Andrew Hennessy](https://github.com/yetanothername) et de ses contributeurs.
Merci de ne pas signaler les problèmes de MoonlightPlus au projet Moonlight.
