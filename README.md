# myown-android-core

[![CI](https://github.com/Pavliin/myown-android-core/actions/workflows/ci.yml/badge.svg)](https://github.com/Pavliin/myown-android-core/actions/workflows/ci.yml)

Bibliothèque commune des applis Android MyOwn : **Agenda**, **Tâches**, **Notes** et **Contacts**. Chaque appli a son dépôt (`myown-agenda`, `myown-taches`, `myown-notes`, `myown-contacts`) et parle directement au serveur, sans serveur intermédiaire.

Les applis sont conçues d'abord pour Nextcloud, dans le cadre de [MyOwn](https://github.com/Pavliin/MyOwn). Agenda, Tâches et Contacts fonctionnent avec tout serveur CalDAV/CardDAV standard (testées avec Nextcloud et Radicale) ; Notes dépend de Nextcloud.

## Où installer les applis et changer de source

| Source | Disponible aujourd'hui ? | Signature | Mise à jour possible par-dessus |
|---|---|---|---|
| **GitHub Releases** ([Agenda](https://github.com/Pavliin/myown-agenda/releases), [Tâches](https://github.com/Pavliin/myown-taches/releases), [Notes](https://github.com/Pavliin/myown-notes/releases), [Contacts](https://github.com/Pavliin/myown-contacts/releases)) | **Oui** : APK à télécharger | Clé de publication MyOwn | Google Play |
| **Google Play** | **Pas encore** : publication en préparation | Clé de publication MyOwn (la même) | GitHub Releases |
| **F-Droid** | **Pas encore** | Clé de F-Droid | Aucune autre source |

- **Entre GitHub et Google Play**, il n'y a rien à désinstaller : la clé est la même. Il suffit que la
  version installée ensuite soit au moins aussi récente.
- **Vers F-Droid, ou depuis F-Droid**, Android refuse la mise à jour, car la clé est différente. Il faut
  désinstaller l'appli, en suivant les étapes ci-dessous.

> **⚠️ Synchroniser avant de désinstaller.** La désinstallation efface la copie gardée sur le téléphone.
> Une modification qui n'est pas encore partie vers le serveur serait perdue.

1. **Synchroniser et vérifier sur le serveur** : avec une connexion internet, ouvrir l'appli, lancer une
   synchronisation, puis vérifier dans Nextcloud (ou sur votre serveur) que les dernières modifications
   y sont.
2. **Désinstaller** l'appli.
3. **Installer** l'appli depuis la nouvelle source.
4. **Se reconnecter** au serveur : les données reviennent à la première synchronisation.

La désinstallation efface aussi les identifiants et les **réglages de l'appli**, qui sont à refaire. Pour
**Contacts**, les contacts du compte « MyOwn » disparaissent du téléphone jusqu'à la nouvelle
synchronisation ; ils restent sur le serveur.

## Contenu

| Module | Rôle |
|---|---|
| `dav` (JVM pur, testable sans Android) | iCalendar (analyse et écriture sans perte, dépliage des lignes), récurrences RRULE/RDATE/EXDATE, fusion à trois au niveau des propriétés iCalendar, client WebDAV/CalDAV/CardDAV (découverte standard RFC 6764 : adresse saisie, `/.well-known`, puis `/remote.php/dav/` de Nextcloud ; synchro `sync-collection` + `calendar-multiget` / `addressbook-multiget`, ETag), vCard 3.0/4.0 (lecture et écriture sans perte : seules les valeurs modifiées sont réécrites), Login Flow v2 et API OCS de Nextcloud (partages, recherche de comptes, réglages Notes), fichiers WebDAV, fusion de texte ligne à ligne, en-tête YAML des notes, saisie rapide en français ou en anglais (« demain 14h », « avant vendredi », « chaque lundi » ; « tomorrow 2pm », « by friday », « every monday »), description d'une récurrence en français ou en anglais |
| `android` (bibliothèque Android) | Connexion (Login Flow de Nextcloud dans un onglet personnalisé, ou identifiant et mot de passe pour tout serveur CalDAV/CardDAV), mot de passe d'appli chiffré par le Keystore, thème Material 3 (sombre par défaut, couleurs du téléphone), composants communs (réglages, sélecteurs de date, d'heure et de récurrence), textes traduits (`tr()`, anglais par défaut, français dans `values-fr`), dates dans la langue de l'interface et au format 12 h / 24 h du téléphone, rappels locaux (AlarmManager, reprogrammés au démarrage) |

## Utilisation dans une appli (build composite)

Les applis ne consomment pas de paquet publié : elles incluent ce dépôt comme sous-module `core/`,
figé sur un commit (CI, releases, F-Droid), ou le clone voisin `../myown-android-core` s'il existe
(développement). Une release d'appli fige le sous-module sur le commit du clone voisin.

```kotlin
// settings.gradle.kts de l'appli
dependencyResolutionManagement {
    versionCatalogs { create("libs") { from(files("../myown-android-core/gradle/libs.versions.toml")) } }
}
includeBuild("../myown-android-core")
```

```kotlin
// app/build.gradle.kts
dependencies { implementation("app.myown.core:android:0.1.0") }
```

Le catalogue de versions est partagé : une montée de version de Compose, Room, etc. se fait à un seul endroit pour toutes les applis.

## Construire et tester

Pré-requis : JDK 17, SDK Android (plateforme 36, build-tools 36). `local.properties` contient `sdk.dir=…` (non versionné).

```bash
./gradlew :dav:test :android:testDebugUnitTest
```

Les tests d'intégration (`IntegrationTest` contre Nextcloud, `RadicaleTest` contre Radicale) sont ignorés sans serveur. La CI les lance à chaque modification, sur deux serveurs jetables. Pour faire de même chez soi (Docker et Python nécessaires) :

```bash
scripts/ci/nextcloud.sh   # conteneur « myown-nextcloud » sur localhost:8080
scripts/ci/radicale.sh    # localhost:5232
NC_URL=http://localhost:8080 NC_USER=test-android NC_APP=ci-test-android-jetable NC_USER2=test-android2 \
RADICALE_URL=http://localhost:5232 RADICALE_USER=test-android RADICALE_PASSWORD=ci-radicale-jetable \
  ./gradlew :dav:test
docker rm -f myown-nextcloud   # une fois fini
```

## Choix

- **Pas de dépendance iCalendar** (ical4j pèse plusieurs Mo et réécrit les objets) : l'analyseur maison garde intactes les propriétés inconnues, pour ne rien abîmer de ce qu'écrivent Nextcloud ou Thunderbird.
- **Hors ligne d'abord** : chaque appli garde un cache Room, envoie ses modifications avec `If-Match` et fusionne en cas de conflit (412) au lieu d'écraser.
- **Une tâche datée ou une échéance**, distinction demandée pour Tâches et Agenda. Pour rester compatible avec l'appli Tasks de Nextcloud :
  - date (« à faire ce jour-là ») = `DTSTART` et `DUE` le même jour ;
  - échéance (« à faire avant ») = `DUE` seul ;
  - période = `DTSTART` puis `DUE`.
- **Tâche récurrente terminée** : une copie terminée est créée (historique) et la tâche passe à l'occurrence suivante. Option « répéter à partir de la réalisation » via `X-MYOWN-REPEAT-FROM:COMPLETION`.
- **Deux langues, anglais par défaut** : les textes sont dans `res/values/strings.xml` (anglais) et `res/values-fr/strings.xml` (français) de chaque module ; un téléphone réglé dans une autre langue reçoit l'anglais. Dans le code, `tr(R.string.x, …)` (et `trn` pour un pluriel) marche partout, composables, dépôts, synchro et notifications compris ; l'appli appelle `Tr.init(this)` au démarrage. Le module `dav`, sans ressources Android, choisit seul entre français et anglais pour la saisie rapide (`QuickAdd.Lang`), les récurrences (`RRuleText`) et ses rares messages d'erreur. Ajouter un texte = une entrée dans les deux fichiers ; Lint signale ce qui manque.

Le journal des étapes, des décisions et des problèmes rencontrés est dans [`docs/journal.md`](docs/journal.md).

## Confidentialité et publication

- [Politique de confidentialité](CONFIDENTIALITE.md) des quatre applis : aucune donnée collectée,
  tout reste entre le téléphone et le serveur choisi.
- [Publication](docs/publication.md) : clé de signature, réponses de la Play Console (sécurité des
  données, autorisations), test fermé, F-Droid.
- [Guide des testeurs](docs/guide-testeurs.md) : une page à leur envoyer avec le lien du test.

## Licence

AGPL-3.0, comme MyOwn.
