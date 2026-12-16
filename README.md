# Entretien voies

App Android de terrain pour les entretiens voies du métro : photo de l'étiquette (lecture dans le téléphone, sans réseau), position Gauche / Centré / Droite, PK, photo du module, état OK / NOK, tableau par voie et export Excel au format du formulaire 119.

## Installer
Ouvrir **Releases** (à droite sur la page du dépôt), prendre la dernière version, toucher le fichier `.apk`, puis l'installer.

## Comment c'est fait
- `app/src/main/assets/index.html` : l'app elle-même (page web, la même que la version Claude).
- `app/src/main/java/.../MainActivity.kt` : la caméra, la lecture d'étiquette (Google ML Kit) et l'enregistrement dans Téléchargements.
- `web/` : les sources de la page (`part_head.html` + `part_script.html`, assemblées en `index.html`).
- `.github/workflows/build.yml` : GitHub fabrique l'APK à chaque envoi sur `main` et le publie dans Releases.
