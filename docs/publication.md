# Publication des applis : Google Play et F-Droid

Les réponses à donner dans la Play Console, et ce qu'il faut pour chaque canal. Elles valent pour
les quatre applis, sauf mention contraire. À relire à chaque nouvelle autorisation ou nouveau type
de donnée : la fiche doit dire exactement ce que fait l'appli.

## Ce qui est déjà prêt dans chaque dépôt

- Textes de la fiche, icône 512 px, bannière 1024×500 et notes de version, en français et en
  anglais : `fastlane/metadata/android/fr-FR/` et `en-US/` (lus tels quels par F-Droid, à copier
  dans la Play Console). Les notes de version des deux langues viennent du CHANGELOG (section
  « Non publié », l'anglais après une ligne `<!-- en -->`).
  Captures d'écran dans `images/phoneScreenshots/` (2 au moins pour Play), à refaire quand l'appli change.
- `scripts/release.sh X.Y.Z` puis `git push origin master vX.Y.Z` : le workflow « Release »
  produit l'APK signé (GitHub Release) et l'AAB pour Play (artefact du workflow, 90 jours).
- Politique de confidentialité, commune :
  <https://github.com/Pavliin/myown-android-core/blob/master/CONFIDENTIALITE.md>

## Clé de signature

Une seule clé de publication pour les quatre applis, créée sur l'ordinateur (pas dans la Play
Console), gardée dans Vaultwarden et sur la clé USB de secours. Elle signe les APK des GitHub
Releases et sert de clé de l'appli pour Play (« utiliser ma propre clé » à l'activation de Play App
Signing), pour qu'un APK de GitHub et une mise à jour Play soient interchangeables. La perdre
empêche toute mise à jour hors Play : il faudrait republier sous un autre identifiant.

Secrets à définir dans chaque dépôt d'appli (Settings → Secrets and variables → Actions) :
`MYOWN_KEYSTORE_BASE64`, `MYOWN_KEYSTORE_PASSWORD`, `MYOWN_KEY_ALIAS`, `MYOWN_KEY_PASSWORD`.

## Fiche Play

| | Agenda | Tâches | Notes | Contacts |
|---|---|---|---|---|
| Nom | Agenda MyOwn | Tâches MyOwn | Notes MyOwn | Contacts MyOwn |
| Catégorie | Productivité | Productivité | Productivité | Communication |
| Identifiant | `app.myown.agenda` | `app.myown.taches` | `app.myown.notes` | `app.myown.contacts` |

Gratuit, sans publicité, sans achat intégré. Public cible : 18 ans et plus (évite le questionnaire
« Familles » ; rien n'est destiné aux enfants). Classification du contenu : aucun contenu sensible,
interaction entre utilisateurs : « Oui » pour Notes (partage de notes entre comptes du serveur) et,
à partir de la version qui permet d'inviter des participants, pour Agenda ; « Non » pour les deux autres. Pas à pas : [procedure-play-console.md](procedure-play-console.md).

**Accès à l'appli** (l'examen de Google doit pouvoir se connecter) : « Certaines fonctionnalités
sont restreintes ». Fournir l'adresse d'un serveur et un compte de démonstration, sans données
réelles, et sa démarche (« Autre serveur, ou connexion par mot de passe », puis adresse,
identifiant, mot de passe). À créer avant le premier envoi en examen.

## Sécurité des données (Data safety)

Point clé : pour Google, « collecter » veut dire envoyer des données hors du téléphone, donc une
synchronisation en est une à première vue. Mais sa foire aux questions précise qu'un envoi choisi par
la personne vers **son propre** stockage en ligne (elle cite Drive et Dropbox), auquel le développeur
n'a jamais accès, n'a en général pas à être déclaré
([Sécurité des données](https://support.google.com/googleplay/android-developer/answer/10787469),
consultée le 28 décembre 2026). Un serveur personnel n'y est pas cité : c'est notre lecture.

| Question | Réponse |
|---|---|
| L'appli collecte-t-elle ou partage-t-elle des données ? | **Non** |
| Les données sont-elles chiffrées en transit ? | Oui (HTTPS) ; la question n'est pas posée si « Non » ci-dessus |
| Peut-on demander la suppression des données ? | Se déconnecter ou désinstaller efface tout du téléphone ; le reste est sur le serveur de la personne |

Si un examinateur conteste, déclarer les types de données de l'appli concernée, collectés, non partagés,
obligatoires, usage « Fonctionnement de l'application », chiffrés en transit. Ne pas invoquer le
« traitement éphémère » : il vise des données gardées en mémoire le temps d'une demande, ce n'est pas
notre cas. Agenda et Contacts ont leurs réponses détaillées dans `docs/play-console.md` de leur dépôt.

## Autorisations à déclarer

**Contacts (Contacts MyOwn)** — formulaire « Autorisations sensibles », fonctionnalité principale :

> Contacts MyOwn synchronise les carnets d'adresses du serveur CardDAV de la personne (Nextcloud,
> par exemple) avec le carnet d'adresses du téléphone. READ_CONTACTS et WRITE_CONTACTS servent
> uniquement à lire et écrire les contacts du compte « MyOwn » que l'appli crée dans Android ; les
> contacts des autres comptes ne sont ni lus ni envoyés. Les contacts ne vont qu'au serveur choisi
> par la personne, jamais au développeur. Sans cette autorisation, l'appli n'a aucune fonction.

Vidéo demandée : montrer la connexion, le choix des carnets, puis un contact du serveur dans
l'appli Contacts du téléphone et une modification qui remonte.

**Alarme exacte (Agenda MyOwn)** — `USE_EXACT_ALARM`, réservée aux agendas et réveils :

> Agenda MyOwn est une appli d'agenda : elle affiche les rappels des événements à l'heure exacte
> prévue par la personne (par exemple 15 minutes avant un rendez-vous). Un rappel en retard rend
> la fonction inutile.

**Tâches MyOwn** n'utilise que `SCHEDULE_EXACT_ALARM` (autorisation « Alarmes et rappels » donnée
par la personne, proposée dans les Réglages de l'appli) : rien à déclarer. Sans elle, les rappels
passent par une alarme inexacte.

**Service au premier plan (Notes MyOwn)** — type `dataSync` :

> « Suivi en direct » : pendant qu'une personne fait ses courses à partir d'une liste partagée, ses
> proches la modifient. Le service, lancé explicitement depuis la note, vérifie la note toutes les
> 20 secondes et notifie chaque changement, même écran éteint. Il s'arrête seul au bout de 3 heures
> ou depuis sa notification. Ce suivi doit être immédiat et continu : une tâche différée
> (WorkManager) arriverait trop tard.

Vidéo demandée : ouvrir une note partagée, lancer le suivi, montrer la notification permanente et
une modification faite depuis le web.

## Test fermé (Play, comptes personnels créés après le 13 novembre 2023)

12 testeurs au moins, inscrits sans interruption pendant 14 jours, sur la piste « Test fermé »,
avant de pouvoir demander l'accès à la production. Les inviter par une liste d'adresses ou un
Google Groupe ; ils reçoivent un lien d'inscription puis installent depuis le Play Store (aucun
fichier à leur passer). Les quatre applis peuvent partager la même liste de testeurs, et les
14 jours courent en parallèle.

## F-Droid

F-Droid construit lui-même depuis les sources, à partir des étiquettes, et signe avec sa propre clé :
un APK F-Droid ne se met donc pas à jour par-dessus un APK Play ou GitHub (et inversement).

- La bibliothèque commune est un sous-module `core/` figé : F-Droid le récupère avec
  `submodules: true` dans la recette.
- Les quatre recettes sont prêtes dans [fdroid/](fdroid/LISEZMOI.md), avec ce qu'il reste à faire pour les
  proposer à F-Droid.
- Anti-features : aucune (pas de dépendance non libre, pas de pistage). Les dépendances sont toutes
  AndroidX/Kotlin/OkHttp, sans Google Play Services.
