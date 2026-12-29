# Nouvelles du monde — application Android

Application Android en français qui affiche les nouvelles du monde entier :
international, Europe, Amériques, Asie-Pacifique, Afrique, Moyen-Orient,
économie, sciences, culture et planète.

Sources : flux RSS publics (sans clé) du Monde, de France 24 et de RFI.
Un flux en échec est simplement ignoré, les autres s'affichent quand même.

Fonctions : images des articles, mode sombre, recherche par mot-clé,
filtres par catégorie, actualisation à l'ouverture et bouton « Actualiser »,
notification quotidienne à 9 h et alertes pour les grosses actualités.
Toucher un article l'ouvre dans le navigateur.

## Compiler via GitHub Actions

À chaque push sur `main`, le workflow `.github/workflows/android.yml`
compile l'APK debug et le publie en artifact téléchargeable
**`nouvelles-du-monde-apk`** (onglet Actions du dépôt, en bas de la page du run).

## Installer sur le téléphone

1. Télécharge l'APK (artifact GitHub, ou le fichier fourni directement).
2. Ouvre le fichier téléchargé ; si Android le demande, autorise
   l'installation depuis cette source.
3. Ouvre l'application « Nouvelles du monde » et accepte les notifications
   si tu veux le résumé de 9 h.

C'est un APK debug signé avec la clé de développement : parfait pour un
usage personnel, pas destiné au Play Store.

Package : `fr.nouvellesdumonde.app` — minSdk 26, targetSdk 34, Kotlin natif,
seule dépendance externe : WorkManager.
