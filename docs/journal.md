# Journal de développement des applis Android

Démarré le 16 décembre 2026 (nuit). Trois applis à soi pour remplacer les applis mobiles Nextcloud d'agenda, de tâches et de notes, jugées trop pauvres. But : les installer sur le téléphone dès le lendemain.

## Étapes

1. **Outillage** (sans droits root, tout dans le dossier personnel) :
   - JDK Temurin 17 dans `~/.local/opt` ;
   - SDK Android dans `~/Android/Sdk` : plateforme 35, build-tools 35, platform-tools, émulateur, image système `android-34 google_apis x86_64` ;
   - variables dans `~/Android/env.sh`.
2. **Émulateur « Pixel 8 »** : AVD `pixel8`, 1080×2400 à 420 dpi, 2 Go de RAM, partition de données de 3 Go, lancé sans fenêtre (`-no-window -gpu swiftshader_indirect`).
   - Les captures d'écran se font avec `adb exec-out screencap -p`.
   - Un petit script pilote l'interface par l'arbre d'accessibilité (`uiautomator dump`).
3. **Bibliothèque commune** (`myown-android-core`) :
   - module `dav` : iCalendar, récurrences, CalDAV, WebDAV, OCS, fusions ;
   - module `android` : connexion, thème, composants, rappels.
   - 27 tests unitaires, plus 2 tests d'intégration validés contre le Nextcloud 35 du cluster de dev : aller-retour CalDAV avec jeton de synchro et conflit 412 ; fichiers, partages et recherche de comptes.
4. **Tâches** (`myown-taches`) : listes CalDAV (VTODO), vues Aujourd'hui / À venir / Toutes / Sans date / Terminées, saisie rapide en langage naturel, date ou échéance, récurrences, sous-tâches, rappels, glisser pour terminer ou supprimer avec annulation.
5. **Agenda** (`myown-agenda`) :
   - vues mois, semaine, 3 jours, jour et planning ;
   - édition avec portée sur les séries (cet événement / les suivants / tous) ;
   - les tâches de la liste « Tâches » apparaissent dans l'agenda ;
   - création de tâches depuis l'agenda, ouverture d'une tâche dans l'appli Tâches.
6. **Notes** (`myown-notes`) :
   - fichiers Markdown du dossier Notes de Nextcloud, en WebDAV ;
   - aperçu avec cases à cocher cliquables, édition avec barre d'outils et listes qui se prolongent à la ligne ;
   - étiquettes dans un en-tête YAML, affichées en onglets ;
   - partage en lecture ou modification ;
   - suivi des modifications avec notification et surlignage.

7. **Tests de bout en bout sur l'émulateur**, contre un faux serveur Nextcloud :
   - Le cluster de dev était indisponible (voir plus bas). Un petit serveur Python en mémoire (`fakenc.py`, hors dépôt) imite CalDAV, WebDAV, OCS (partages, comptes) et le réglage de dossier de Notes, avec un jeu de données réaliste.
   - Tâches : vue Aujourd'hui (date du jour + échéances avec compte à rebours, rien de futur ni de non daté), saisie rapide « Appeler Paul avant vendredi !! #famille » (échéance, priorité, étiquette), achèvement avec annulation.
   - Agenda : vues mois, semaine et planning, barres d'approche des échéances, chevauchements, détail et édition d'un événement, modification d'une seule occurrence d'une série (`RECURRENCE-ID` + `SEQUENCE` vérifiés côté serveur), ouverture d'une tâche dans Tâches.
   - Notes : onglets d'étiquettes, aperçu, cases cochées envoyées au serveur, partage avec un compte, modification par « l'autre appareil » (PUT direct) surlignée note ouverte, notification en arrière-plan avec le suivi en direct, tap sur la notification.
   - Les APK de release (R8) se lancent sans plantage.
   - Corrigé pendant ces tests : bouton « Nouvelle tâche » de l'agenda, Entrée de la saisie rapide, dates en minuscules, aperçus des notes sans syntaxe Markdown, titre en double, et surtout le suivi des notes (problème ci-dessous).

8. **Contacts** (`myown-contacts`, 16 décembre) : synchro des carnets CardDAV avec le carnet d'adresses du téléphone, demandée en cours de journée.
   - Pas d'appli de contacts de plus : les contacts doivent servir aux appels, SMS et messageries, donc vivre dans le carnet Android. Mécanisme standard d'Android (compte + adaptateur de synchro), comme DAVx⁵.
   - Bibliothèque : client CardDAV (même synchro que CalDAV) et vCard 3.0/4.0 sans perte (une valeur inchangée réutilise sa ligne d'origine, libellés `itemN.X-ABLABEL` compris), fusion à trois champ par champ. 11 tests unitaires et un test d'intégration contre le Nextcloud 35 de dev.
   - Testé sur l'émulateur contre le Nextcloud de dev (`kubectl port-forward` + `adb reverse`), compte `test-android` : premier import, modification sur le téléphone (rien de perdu côté serveur : catégories, profil Mastodon, libellé, photo, nom affiché), modification sur le serveur, conflit des deux côtés (fusionné), suppression et création dans chaque sens, carnet décoché puis recoché, déconnexion (compte et fiches retirés du téléphone, serveur intact).
   - Corrigé pendant ces tests : indicateur « Synchronisation… » bloqué, fiches en lecture seule dans Google Contacts, nom affiché recomposé par Android, conflit qui écrasait les champs modifiés sur le serveur (problèmes ci-dessous).
   - Écran de connexion commun : il explique désormais les étapes des pages Nextcloud (« Log in », bouton du SSO plutôt que le formulaire, « Grant access »), qui ont dérouté à la première connexion en production.

9. **Abonnements dans l'Agenda** (16 décembre) : les agendas ajoutés dans Nextcloud par « Nouvel abonnement depuis un lien » (par exemple le planning d'une salle de sport) n'apparaissaient pas.
   - Nextcloud ne les présente comme des agendas qu'aux clients qui envoient l'en-tête `X-NC-CalDAV-Webcal-Caching: On` (lu dans `apps/dav/lib/CalDAV/WebcalCaching/Plugin.php`). Ils sont alors en lecture seule, avec une copie rafraîchie par Nextcloud lui-même. La bibliothèque envoie l'en-tête sur toutes ses requêtes ; il est sans effet hors CalDAV.
   - Testé contre le Nextcloud de dev avec un abonnement au lien public d'un autre agenda : l'abonnement apparaît, en lecture seule et sans boutons de modification, et une séance supprimée ou renommée à la source suit après le rafraîchissement de Nextcloud. Test d'intégration ajouté.

10. **Synchro au premier plan** (16 décembre) : une tâche créée dans Tâches n'apparaissait dans l'Agenda qu'après avoir quitté et rouvert l'appli, malgré 20 minutes d'allers-retours.
    - Cause reproduite sur l'émulateur : après un échec de synchro (coupure réseau, serveur injoignable), WorkManager la relance avec un délai qui double (30 s, 1 min, 2 min… jusqu'à 5 h). Les demandes suivantes (retour au premier plan, modification) étaient ajoutées *derrière* cette relance (`APPEND_OR_REPLACE`) et attendaient la fin du délai. Mesuré : tâche invisible 3 min 30 malgré 11 retours au premier plan.
    - Correctif commun (`SyncNow` dans la bibliothèque, Agenda, Tâches et Notes) : une demande remplace la relance en attente (`REPLACE`). Vérifié : la synchro part dès le retour au premier plan, même pendant une panne.
    - Tâches et Agenda se préviennent quand l'une envoie des tâches à Nextcloud (`SyncNudge` : diffusion adressée au paquet, permission « signature »). Vérifié dans les deux sens : l'autre appli se synchronise dans la seconde, même en arrière-plan.
    - Agenda : tirer vers le bas relance une synchro, y compris sur la grille du mois.

## Décisions

- **Un dépôt par appli + une bibliothèque commune** en build composite (`includeBuild`) : pas de publication de paquet à gérer, un seul catalogue de versions.
- **Rendu des échéances dans l'agenda** (proposition faite au lieu du simple dégradé) :
  - le jour J, une pastille avec un drapeau ;
  - les jours précédents (7 au plus, ou depuis le début pour une période), une fine barre en bas de case dont l'opacité monte jusqu'au jour J.
  - Dans le planning et la liste du jour, une section « Échéances à venir » avec le compte à rebours (« dans 3 j »).
  - Une échéance ne ressemble jamais à un événement du jour : on voit qu'elle approche, sans croire qu'il faut la faire ce jour-là.
- **Étiquettes des notes dans un en-tête YAML** (`tags: [courses, maison]`) : l'API Notes n'a qu'une catégorie par note, et les étiquettes collaboratives de Nextcloud sont visibles par tous les comptes de l'installation. L'en-tête voyage avec le fichier, donc avec le partage.
- **Partage des notes par l'API OCS** (celle de l'appli Fichiers) : l'API de l'appli Notes n'expose aucun partage, alors que Nextcloud sait partager le fichier.
- **Liste de courses partagée** (« Suivre cette note ») : Nextcloud ne pousse pas de notification aux applis tierces, donc l'appli interroge l'ETag du fichier :
  - toutes les 15 s quand la note est ouverte ;
  - toutes les 20 s quand l'appli est au premier plan ;
  - toutes les 15 min en arrière-plan (WorkManager) ;
  - ou toutes les 20 s même écran éteint avec le « suivi en direct », un service de premier plan arrêté automatiquement au bout de 3 h.
  - Les lignes changées depuis la dernière visite sont surlignées. Une modification concurrente est fusionnée ligne à ligne au lieu d'écraser.
- **Contacts : synchro vers le carnet du téléphone plutôt qu'une appli de contacts** (voir l'étape 8). Les carnets générés par Nextcloud (« Accounts », « Recently contacted ») sont proposés mais décochés ; un carnet en lecture seule ne peut pas être modifié depuis le téléphone (la version du serveur revient).
- **Signature des APK de release avec la clé de débogage**, en attendant une décision sur une vraie clé de publication (à créer et à sauvegarder par l'utilisateur).

## Problèmes rencontrés

- **Image système ATD (`aosp_atd`) : captures d'écran toutes noires**, quels que soient le mode GPU ou la méthode de capture. Remplacée par l'image `google_apis`.
- **Images système de 8 Go** : fichiers `.img` creux rendus réellement creux avec `fallocate --dig-holes`, environ 7 Go gagnés.
- **OkHttp refuse les caractères non ASCII dans les en-têtes** : le User-Agent « MyOwn Tâches » faisait échouer toutes les requêtes (« Unexpected char 0xe2 »). Corrigé par `asciiHeader()`, qui translittère.
- **HTTP en clair vers `localhost` bloqué par Android** : configuration réseau de débogage, limitée à `localhost` et aux builds de debug.
- **Bouton de connexion caché par le clavier** sur l'écran du mot de passe d'appli : la touche Entrée valide aussi le formulaire.
- **Éviction des pods du cluster de dev** : le téléchargement de l'image système, ajouté à un autre projet qui écrit beaucoup sur le même disque, a fait passer l'espace libre sous le seuil du kubelet k3d (`nodefs.available<5%`).
  - Nextcloud, PostgreSQL et Redis ont été évincés.
  - Le nœud ne lève sa pression disque qu'une fois revenu au-dessus de 15 % libre (seuil 5 % + `evictionMinimumReclaim` de 10 %) ; à 14,7 % il restait bloqué.
  - Rien n'a été modifié sur l'infrastructure.
- **Le certificat TLS du cluster de dev est celui par défaut de Traefik** : tests faits par `kubectl port-forward` sur `http://localhost:8080`, avec `adb reverse` pour l'émulateur.
- **Mots de passe d'appli créés par `occ user:auth-tokens:add`** : leur sortie n'est pas au format attendu par un `grep` naïf. On récupère la valeur sans jamais l'afficher, et on la garde en mode 600 dans le dossier temporaire de la session.
- **Éviction en boucle du cluster de dev, cause réelle** : la pression disque revenait sans cesse. Le kubelet supprime les images pour libérer de la place, la pression se lève, il re-télécharge environ 19 Go d'images, et la pression revient.
  - C'est l'outillage Android (environ 7,7 Go, dont 5,3 Go pour l'émulateur et son image) qui faisait passer le disque sous le seuil une fois toutes les images présentes.
  - Remède : suppression de l'émulateur, de son image et de l'AVD, ainsi que des dossiers de build, une fois les tests finis. `adb` et le SDK de build restent pour installer et reconstruire.
  - Le disque repasse à 17,5 % libre. Après le re-téléchargement des images, il doit rester vers 8 %, au-dessus du seuil d'éviction de 5 %.
- **Suivi des notes : la notification n'arrivait pas** quand on quittait l'appli avec la note ouverte. La relecture de la note ouverte (sans notification) continuait en arrière-plan et absorbait le changement avant le suivi. Elle tourne maintenant seulement au premier plan. Quitter l'écran vaut visite, et la note affichée ne déclenche pas de notification.
- **Une case cochée comptait comme « 1 retirée »** dans la notification : une ligne modifiée apparaît dans le diff comme retirée puis ajoutée. Seuls les vrais retraits sont comptés.
- **Contacts : indicateur « Synchronisation… » bloqué**. `ContentResolver.isSyncPending` reste vrai tant qu'une synchro périodique est planifiée (synchro par JobScheduler). Seul `isSyncActive` est suivi.
- **Contacts en lecture seule dans Google Contacts** (« View-only ») : sans schéma d'édition, Android traite le compte d'une appli tierce en lecture seule. Ajout de `res/xml/contacts.xml` (`EditSchema` avec les champs que la synchro sait écrire), déclaré sur le service de synchro (`android.provider.CONTACTS_STRUCTURE`).
- **Nom affiché recomposé par Android** : « Dr Claire Martin » au lieu du FN « Claire Martin ». Sans précaution, la première modification sur le téléphone aurait changé le FN. Si les parties du nom n'ont pas changé, le FN d'origine est gardé.
- **Conflit de contact : les champs du téléphone écrasaient tous ceux du serveur**. Repéré en préparant le test, avant tout dégât : une note modifiée sur le web aurait été remplacée par l'ancienne. Remplacé par une fusion à trois (dernière version synchronisée, téléphone, serveur) champ par champ, et par ajouts/retraits pour les listes.
- **Compte de test sans carnet** : Nextcloud ne crée le carnet « Contacts » qu'à la première visite du web. L'appli le crée s'il n'existe aucun carnet modifiable.
- **Outil `content` d'adb** : une valeur contenant « : » (nom de compte `user@hôte:port`) n'est pas acceptée dans `--bind` ; on passe le compte en paramètre de l'URI.
- **Disque** : l'émulateur a pu être réinstallé une fois l'ancien cluster `myown-dev` supprimé (76 Go libres) ; avec le cluster `myown-dev2` actif, il reste environ 69 Go.
- **Abonnements : `sync-collection` renvoie une liste vide** sur la copie qu'en garde Nextcloud, alors que les objets y sont. La synchro des abonnements compare donc les ETags (une requête PROPFIND, puis téléchargement de ce qui a changé).
- **Abonnements : Nextcloud annonce VTODO** sur tout abonnement, même un flux d'événements, ce qui l'aurait fait apparaître comme liste dans Tâches. On reconnaît les abonnements par une seconde requête sans l'en-tête (type `cs:subscribed`), et ils ne comptent jamais comme listes de tâches.
- **Synchro bloquée derrière une relance** : `ExistingWorkPolicy.APPEND_OR_REPLACE` met une nouvelle demande en attente derrière un travail en relance (backoff exponentiel), au lieu de la lancer. Remplacé par `REPLACE` ; une synchro interrompue est sans danger, les modifications restent marquées « à envoyer ».
- **Test du premier plan trop rapide** : `ProcessLifecycleOwner` attend 700 ms avant de considérer l'appli en arrière-plan. Un retour en moins d'une seconde ne déclenche pas de synchro ; les tests attendent donc 2 à 3 s.
- **Nextcloud limite la création d'agendas** (429 « Too many calendars created ») après plusieurs tests d'intégration : liste de test créée avec `occ dav:create-calendar`.

## Ouverture à tout serveur CalDAV/CardDAV (17 décembre)

- **Constat** avant la publication : Agenda, Tâches et Contacts ne marchaient qu'avec Nextcloud. La découverte partait toujours de `/remote.php/dav/`, et la connexion demandait l'identité du compte à l'API OCS.
- **Découverte standard** (`DavDiscovery`, RFC 6764) : `current-user-principal` est cherché à l'adresse saisie, puis à `/.well-known/caldav` ou `carddav`, puis à `/remote.php/dav/`, puis à la racine. Le principal donne la collection d'accueil. Un 401 ne coupe pas la recherche : la redirection `.well-known` d'un Nextcloud peut viser un autre hôte (le cluster de dev, par la redirection de port, renvoie vers son nom public), et OkHttp n'y envoie pas les identifiants. Tests sur un faux serveur : Radicale à la racine, Baïkal sous `/dav.php`, Nextcloud sans `.well-known`, redirection vers un autre hôte, mauvais mot de passe.
- **Connexion** : `LoginScreen(otherServers = "CalDAV" | "CardDAV")`. Si le Login Flow n'existe pas, l'écran ouvre la connexion par identifiant et mot de passe. Si l'API OCS ne répond pas, le compte est validé par la découverte DAV. Notes garde le comportement Nextcloud seul.
- **Testé** sur l'émulateur avec Radicale 3.9 en local : Agenda (création d'agenda, événement dans les deux sens), Tâches (adresse CalDAV complète, création de liste, saisie rapide), Contacts (création du carnet, contact dans les deux sens). Puis Tâches de nouveau contre le Nextcloud de dev, où la redirection `.well-known` vise un autre hôte.

## Version anglaise (18 décembre)

- **Constat** : tous les textes étaient en français, écrits en dur dans le code (environ 460, cœur compris), y compris des formats de date (`Locale.FRANCE`) et la saisie rapide de Tâches.
- **Extraction** : un script a relevé les chaînes destinées à l'écran et les a remplacées par `tr(R.string.…)`, ressources en anglais par défaut (`values/`) et en français (`values-fr/`). Choix de `tr()` plutôt que `stringResource()` : un seul appel, valable aussi hors composable (dépôts, synchro, notifications), sans changer les signatures. Les énumérations gardent un identifiant de ressource et traduisent à la lecture (`label`), pour suivre un changement de langue.
- **Dates** : motifs dans les ressources (« ven. 18 déc. » / « Fri, Dec 18 »), heure en 12 h ou 24 h selon le réglage du téléphone (`Tr.is24Hour`). La colonne des heures du planning s'élargit en 12 h.
- **Saisie rapide** : vocabulaire anglais à côté du français (« tomorrow 2pm », « by friday », « every monday », « on the 24th », « December 24 »), même règles. En anglais, « 5/1 » se lit jour/mois, sauf sur un téléphone réglé aux États-Unis (mois/jour) ; une date impossible dans un sens est lue dans l'autre. Tests ajoutés.
- **Fiches des stores** en anglais (`fastlane/metadata/android/en-US/`), bannière en anglais. `release.sh` tire aussi les notes anglaises du CHANGELOG (après une ligne `<!-- en -->`) et refuse une release sans elles.
- **Au passage** : dans Notes, le bandeau « lignes modifiées » devait être mis en évidence, mais le test portait sur le mot « changé », absent du texte ; c'est corrigé.
- **Testé** sur l'émulateur dans les deux langues : les quatre applis, la saisie rapide, une récurrence, les réglages.
