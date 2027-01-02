# Procédure : créer les fiches dans la Play Console

À dérouler une fois par appli. Les réponses imposées sont données telles quelles ; les textes
viennent des dossiers `fastlane/metadata/android/fr-FR/` (français) et `en-US/` (anglais) de
chaque dépôt. Les justifications et la
« Sécurité des données » sont détaillées dans [publication.md](publication.md).

Les libellés de la Console changent de temps en temps : se fier à l'intitulé de la section plus
qu'à l'emplacement exact du bouton.

## Valeurs par appli

| | Agenda | Tâches | Notes | Contacts |
|---|---|---|---|---|
| Nom de l'appli | Agenda MyOwn | Tâches MyOwn | Notes MyOwn | Contacts MyOwn |
| Identifiant (package) | `app.myown.agenda` | `app.myown.taches` | `app.myown.notes` | `app.myown.contacts` |
| Dépôt | `myown-agenda` | `myown-taches` | `myown-notes` | `myown-contacts` |
| Catégorie | Productivité | Productivité | Productivité | Communication |
| Autorisation à déclarer | Alarme exacte | aucune | Service au premier plan | Contacts |
| Partage entre utilisateurs (classification) | Non | Non | **Oui** | Non |

Communes aux quatre :

- Politique de confidentialité :
  `https://github.com/Pavliin/myown-android-core/blob/master/CONFIDENTIALITE.md`
- Site web : `https://github.com/Pavliin/<dépôt>`
- Langue par défaut : **Français (France) – fr-FR**
- Clé de signature : `~/.local/share/myown-release/myown-release.p12`, alias `myown`, mot de passe
  dans `mot-de-passe.txt` du même dossier.

Version à publier : `X.Y.Z` désigne partout la dernière version publiée de l'appli, `<code>` son
`versionCode` (`X × 10000 + Y × 100 + Z`). Exemple : pour la 0.2.0, étiquette `v0.2.0` et notes de
version `200.txt`.

## 0. Avant de commencer (une fois)

1. Sauvegarder le dossier `~/.local/share/myown-release/` (clé + mot de passe) dans Vaultwarden
   (pièce jointe d'une entrée « Clé de publication Android MyOwn ») et sur la clé USB de secours.
2. Récupérer le fichier `.aab` de la release : dépôt GitHub → Actions → workflow « Release » de
   l'étiquette `vX.Y.Z` → artefact `myown-<appli>-vX.Y.Z-play` (à dézipper).
3. Télécharger l'outil PEPK (lien donné à l'étape 5.3) une fois pour toutes.

## 1. Créer l'appli

Accueil → **Créer une application**.

| Champ | Valeur |
|---|---|
| Nom de l'application | voir le tableau (« Agenda MyOwn », …) |
| Langue par défaut | Français (France) – fr-FR |
| Application ou jeu | Application |
| Gratuite ou payante | **Gratuite** (définitif : une appli gratuite ne peut plus devenir payante) |
| Déclarations | cocher « Règles du programme pour les développeurs » et « Lois des États-Unis sur l'exportation » |

## 2. Configurer l'appli (tableau de bord → « Configurer votre application »)

Chaque tâche s'ouvre, se remplit, puis **Enregistrer**.

1. **Définir la politique de confidentialité** : l'URL commune ci-dessus.
2. **Accès à l'application** : « Tout ou partie des fonctionnalités sont soumises à des
   restrictions » → **Ajouter des instructions** :
   - Nom : `Compte de démonstration`
   - Nom d'utilisateur / mot de passe : ceux du compte de démonstration (voir `publication.md`)
   - Autres informations : `Sur l'écran de connexion, toucher « Autre serveur, ou connexion par
     mot de passe », saisir l'adresse <adresse du serveur>, puis l'identifiant et le mot de passe.
     Le compte contient des données fictives.`
   - Pour Notes (Nextcloud uniquement) : `Toucher « Se connecter », saisir l'adresse <adresse>,
     puis l'identifiant et le mot de passe sur la page de connexion qui s'ouvre.`
3. **Annonces** : **Non, mon application ne contient pas d'annonces**.
4. **Classification du contenu** → Commencer le questionnaire :
   - Adresse e-mail : la vôtre (pour le certificat IARC, non publique)
   - Catégorie : **Toutes les autres catégories d'applications** (ni jeu, ni réseau social)
   - Toutes les questions sur la violence, la sexualité, le langage, les drogues, les jeux
     d'argent : **Non**
   - « Les utilisateurs peuvent-ils interagir ou échanger du contenu ? » : **Oui pour Notes**
     (partage de notes entre comptes du serveur) et **pour Agenda** dès la version qui permet d'inviter des
     participants, **Non** pour les deux autres
   - « Partage la position de l'utilisateur ? » : Non. « Achats numériques ? » : Non.
   - « Navigateur web ou moteur de recherche non restreint ? » : Non
5. **Public cible et contenu** : tranche d'âge **18 ans et plus** uniquement ; « Peut attirer les
   enfants ? » : **Non**.
6. **Appli d'actualités** : Non.
7. **Santé** (si posé) : aucune fonctionnalité de santé.
8. **Fonctionnalités financières** : aucune.
9. **Appli gouvernementale** : Non.
10. **Identifiant publicitaire** : **Non** (aucune bibliothèque ne l'utilise).
11. **Sécurité des données** :
    - « Votre application collecte-t-elle ou partage-t-elle des types de données utilisateur
      requis ? » : **Non**
    - Enregistrer, puis **Envoyer**.
12. **Autorisations** (apparaît après l'envoi du premier AAB, étape 5) :
    - Agenda : « Alarmes exactes » → usage principal **Agenda / rappels d'événements** ; texte dans
      `publication.md`.
    - Notes : « Services de premier plan » → type **Synchronisation des données** ; texte et vidéo
      dans `publication.md` (la vidéo : enregistrement d'écran du téléphone, mis sur YouTube en
      « non répertoriée »).
    - Contacts : « Contacts » → **Synchronisation des contacts avec un service** ; texte et vidéo dans
      `publication.md`.
    - Tâches : rien.

## 3. Fiche Play Store principale

Développer (croissance) → Présence sur le Play Store → **Fiche Play Store principale**.

| Champ | Source dans le dépôt |
|---|---|
| Nom de l'application (30 car. max) | `fastlane/metadata/android/fr-FR/title.txt` |
| Brève description (80 car. max) | `short_description.txt` |
| Description complète (4 000 car. max) | `full_description.txt` (les `<b>` sont acceptés) |
| Icône 512 × 512 | `images/icon.png` |
| Image de présentation 1024 × 500 | `images/featureGraphic.png` |
| Captures d'écran du téléphone (2 à 8) | `images/phoneScreenshots/*.png`, dans l'ordre des numéros |

Pas de vidéo, pas de captures tablette (facultatives). Enregistrer.

Puis la **version anglaise** de la fiche : en haut de la page, **Gérer les traductions** →
**Ajouter vos propres traductions** → **Anglais (États-Unis) – en-US** → Appliquer. Choisir
« Anglais (États-Unis) » dans le sélecteur de langue de la fiche et remplir les mêmes champs depuis
`fastlane/metadata/android/en-US/` (la bannière y est en anglais ; icône et captures sont les mêmes).
Enregistrer.

Puis **Paramètres du Store** (même menu) :

- Catégorie : voir le tableau. Tags : 2 à 5 parmi ceux proposés (« Agenda », « Tâches »…).
- Coordonnées : **adresse e-mail publique** (obligatoire, affichée sur la fiche : une adresse
  dédiée aux applis plutôt que la personnelle), site web = dépôt GitHub. Pas de téléphone.

## 4. Pays

Test et publication → Production → **Pays/régions** : France (et les pays francophones voisins si
vous voulez : Belgique, Suisse, Luxembourg, Canada). La piste de test fermé a sa propre liste, à
remplir à l'étape 5.

## 5. Test fermé et première version

1. Tester → **Test fermé** → piste « Closed testing – Alpha » → **Gérer la piste**.
2. Onglet **Testeurs** : **Créer une liste d'adresses e-mail** (« Testeurs MyOwn », les 12 adresses
   Gmail ou comptes Google) — la même liste servira aux quatre applis. Commentaires : votre
   adresse e-mail. Enregistrer. Onglet Pays : France.
3. **Créer une release**. À la première, la Console demande la signature :
   - **Choisir une clé de signature** → **Utiliser une autre clé** → **Exporter et importer une clé
     à partir d'un keystore Java**.
   - Télécharger `pepk.jar` et la clé publique de chiffrement proposées, puis :

     ```bash
     java -jar pepk.jar --keystore=$HOME/.local/share/myown-release/myown-release.p12 \
       --alias=myown --output=myown-pepk.zip --include-cert --rsa-aes-encryption \
       --encryption-key-path=encryption_public_key.pem
     ```

     Le mot de passe demandé (deux fois) est celui de `mot-de-passe.txt`. Envoyer `myown-pepk.zip`.
   - Ne **pas** ajouter de clé d'importation distincte : la même clé sert à signer les envois.
   - Raison : la même clé signe les APK des GitHub Releases, qui restent ainsi interchangeables avec
     ceux de Play.
4. **Importer** l'AAB `myown-<appli>-X.Y.Z.aab`. Nom de la release : `X.Y.Z` (proposé d'office).
   Notes de version : coller le contenu de `fastlane/metadata/android/fr-FR/changelogs/<code>.txt`
   entre les balises `<fr-FR>` … `</fr-FR>`, puis celui de `en-US/changelogs/<code>.txt` entre
   `<en-US>` … `</en-US>`.
5. **Suivant** → corriger les éventuels avertissements → **Enregistrer** → **Envoyer pour examen**
   (Vue d'ensemble de la publication → Envoyer les modifications).
6. Après validation (quelques heures à quelques jours), onglet **Testeurs** → **Copier le lien** :
   c'est le lien à envoyer aux testeurs. Chacun l'ouvre, accepte, puis installe depuis le Play
   Store.

Pour les applis suivantes : recommencer l'étape 5.3 avec la même commande,
la clé publique de chiffrement est propre à chaque appli : la télécharger à chaque fois.

## 6. Accès à la production

Quand les 12 testeurs sont inscrits depuis 14 jours sans interruption : tableau de bord → **Demander
l'accès à la production**. Le questionnaire porte sur le test : comment les testeurs ont été
recrutés (famille et amis, utilisateurs de MyOwn), ce qu'ils ont remonté, ce qui a été corrigé,
pourquoi l'appli est prête. Répondre honnêtement, en quelques phrases.

Ensuite, chaque nouvelle version : `scripts/release.sh X.Y.Z`, pousser l'étiquette, récupérer l'AAB,
l'importer dans la piste voulue.
