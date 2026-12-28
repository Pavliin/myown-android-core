# Recettes F-Droid

Une recette par appli, prête à copier dans le dossier `metadata/` de
[fdroiddata](https://gitlab.com/fdroid/fdroiddata). Rien n'a été envoyé à F-Droid.

| Appli | Recette | Version construite |
|---|---|---|
| Tâches | [app.myown.taches.yml](app.myown.taches.yml) | 0.2.0 |
| Agenda | [app.myown.agenda.yml](app.myown.agenda.yml) | 0.2.0 |
| Notes | [app.myown.notes.yml](app.myown.notes.yml) | 0.2.0 |
| Contacts | [app.myown.contacts.yml](app.myown.contacts.yml) | 0.2.0 |

## Ce qui a été vérifié (28 décembre 2026, fdroidserver 2.4.6)

- `fdroid lint` ne signale rien, et `fdroid rewritemeta` ne change rien (le format demandé par F-Droid).
- `fdroid build` part de l'étiquette `v0.2.0`, récupère le sous-module `core/`, contrôle les sources et
  produit un APK **non signé** pour chaque appli, sans aucune clé.
- Les textes de `fastlane/metadata/android/` décrivent des fonctions présentes dans la version 0.2.0. Icônes et captures d'écran y sont.

Les lignes `prebuild` remplacent Java 17 par Java 21 : le serveur de F-Droid (Debian 13) n'a que Java 21.

## Ce qu'il reste à faire soi-même

1. Attendre, au choix, la prochaine version : les recettes marchent dès aujourd'hui avec la 0.2.0, et
   F-Droid prendra ensuite chaque nouvelle étiquette `vX.Y.Z` tout seul.
2. Créer un compte sur <https://gitlab.com>, puis une copie (« Fork ») de fdroiddata.
3. Dans cette copie, une branche par appli, avec sa recette dans `metadata/`. Commencer par Tâches seule : les remarques
   des relecteurs vaudront pour les trois autres.
4. Attendre que le contrôle automatique de cette copie soit vert, puis ouvrir la demande de fusion et répondre aux
   relecteurs. Ce sont des bénévoles : l'attente peut être longue.

## Refaire l'essai

Avec Java 21 et le SDK Android, dans un dossier vide :

```bash
pip install fdroidserver
git clone https://gitlab.com/fdroid/gradlew-fdroid.git
mkdir metadata && cp …/docs/fdroid/*.yml metadata/
printf 'sdk_path: %s\ngradle: %s\n' "$ANDROID_HOME" "$PWD/gradlew-fdroid/gradlew-fdroid" > config.yml
git init && git add metadata && git commit -m essai     # fdroid lit la date du dernier commit
fdroid lint app.myown.taches                            # catégories : copier config/ de fdroiddata
fdroid build --no-tarball app.myown.taches:200          # APK dans unsigned/
```
