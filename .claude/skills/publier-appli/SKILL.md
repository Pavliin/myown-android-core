---
name: publier-appli
description: À utiliser pour préparer ou publier une version d'une appli Android MyOwn (Agenda, Tâches, Notes, Contacts), ses notes de version, sa fiche Google Play ou F-Droid. Vérifie textes, autorisations et version avant l'étiquette.
---

# Publier une appli Android MyOwn

`scripts/release.sh` de chaque appli fait le travail mécanique. Ce skill couvre ce qu'il ne vérifie pas. Pousser l'étiquette publie un APK signé : **ne pousse `master` et l'étiquette qu'avec un accord explicite pour cette version**. Une tâche autonome s'arrête au commit de release, non poussé.

## 1. État de départ

- Clone voisin `../myown-android-core` présent, propre et **poussé** : la release fige l'appli sur son commit.
- CI verte sur `master` pour l'appli et pour la bibliothèque. Une modification de la bibliothèque se teste dans les quatre applis (sa CI le fait).
- `git status` propre, étiquette `vX.Y.Z` libre.

## 2. Vérifications avant la version

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

- **Textes** : chaque clé de `res/values/strings.xml` (anglais) existe dans `res/values-fr/strings.xml`, et inversement. Aucun texte en dur dans le code.
- **Base Room** : si une entité a changé, le numéro de version monte, le schéma exporté est ajouté dans `app/schemas/` et la migration est testée depuis la version publiée. Sans migration, les données locales des utilisateurs sont en jeu.
- **Autorisations** : `git diff <dernière étiquette> -- app/src/main/AndroidManifest.xml ../myown-android-core/android/src/main/AndroidManifest.xml`. Une nouvelle autorisation ou un nouveau type de donnée oblige à relire `docs/publication.md` et la politique de confidentialité avant de publier.
- **APK de release lancé** sur un appareil ou un émulateur, pas seulement compilé : R8 peut casser ce que le build de débogage ne montre pas. Dis-le clairement si tu n'as pas pu le faire.

## 3. Notes de version

Section `## [Non publié]` du `CHANGELOG.md` : le français, puis une ligne `<!-- en -->`, puis l'anglais. **500 caractères au plus par langue** : le script coupe le reste sans prévenir. Écris ce que la personne verra changer, pas les détails du code.

```bash
awk '/^## \[Non publié\]/{on=1;next} /^## \[/{on=0} on' CHANGELOG.md > /tmp/notes.md
sed '/^<!-- en -->$/,$d' /tmp/notes.md | wc -m
sed '1,/^<!-- en -->$/d' /tmp/notes.md | wc -m
```

## 4. Créer la version

`./scripts/release.sh X.Y.Z`, puis relis `git show --stat` et les deux fichiers `changelogs/<versionCode>.txt`. Le code vaut `MAJEUR*10000 + MINEUR*100 + CORRECTIF`.

## 5. Publier, après l'accord

`git push origin master vX.Y.Z`. Vérifie que le workflow « Release » est vert et que la GitHub Release contient l'APK et son empreinte. L'AAB pour Google Play est un artefact gardé 90 jours.

La Play Console se remplit à la main avec `docs/procedure-play-console.md`. Donne à Robin l'AAB à prendre, les deux textes à coller et les déclarations qui changent. N'envoie rien en examen à sa place.

## Pièges

- La clé et les mots de passe de publication ne s'affichent jamais et n'entrent dans aucun dépôt.
- Un émulateur et son image prennent plus de 5 Go. Vérifie l'espace libre avant, supprime-les après.
- Une étiquette publiée ne se déplace pas : corrige avec une nouvelle version.
