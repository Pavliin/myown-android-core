# Politique de confidentialité des applis Android MyOwn

*English version below.*

Cette politique s'applique aux quatre applis Android MyOwn :

- **Agenda MyOwn** (`app.myown.agenda`) ;
- **Tâches MyOwn** (`app.myown.taches`) ;
- **Notes MyOwn** (`app.myown.notes`) ;
- **Contacts MyOwn** (`app.myown.contacts`).

Dernière mise à jour : 28 décembre 2026.

## En bref

Les applis ne collectent **aucune** donnée pour leur développeur. Elles n'ont ni publicité, ni mesure d'audience, ni rapport de plantage envoyé ailleurs, ni bibliothèque tierce qui le ferait. Vos données ne circulent qu'entre votre téléphone et **le serveur que vous avez choisi** : votre Nextcloud, ou un autre serveur CalDAV ou CardDAV.

## Les données que les applis traitent

| Donnée | Pourquoi | Où elle va |
|---|---|---|
| Adresse du serveur, identifiant, mot de passe d'application (ou mot de passe) | Se connecter à votre serveur | Gardés sur le téléphone, chiffrés par une clé du Keystore Android. Envoyés uniquement à votre serveur, pour s'y authentifier. |
| Agendas et événements (Agenda) ; listes et tâches (Tâches, Agenda) | Les afficher, les modifier, les synchroniser | Entre le téléphone et votre serveur. Copie locale dans l'espace privé de l'appli, pour le travail hors ligne. |
| Adresse e-mail de votre compte, adresses des personnes invitées à un événement (Agenda) | Reconnaître vos invitations, y répondre, inviter quelqu'un | La vôtre est lue sur votre serveur et gardée sur le téléphone. Celles des invités sont enregistrées dans l'événement, sur votre serveur : c'est lui qui envoie les invitations. |
| Notes et leurs partages (Notes) | Les afficher, les modifier, les partager avec des comptes de votre serveur | Entre le téléphone et votre serveur Nextcloud. Copie locale dans l'espace privé de l'appli, images des notes comprises. |
| Contacts du compte « MyOwn » (Contacts) | Synchroniser vos carnets d'adresses avec le carnet du téléphone | Entre le carnet d'adresses du téléphone, sous le compte « MyOwn », et votre serveur. Copie des fiches dans l'espace privé de l'appli. |

**Contacts MyOwn** ne lit et n'écrit que les contacts de son propre compte « MyOwn ». Les contacts des autres comptes du téléphone (Google, carte SIM, autres applis) ne sont ni lus ni envoyés.

Les échanges avec le serveur passent par HTTPS. Une adresse en `http://` n'est acceptée que dans les versions de développement, pour un serveur de test sur l'ordinateur.

Avec Nextcloud, la connexion se fait dans votre navigateur (Login Flow). L'appli ne voit jamais votre mot de passe : Nextcloud lui remet un mot de passe d'application, que vous pouvez révoquer dans Paramètres → Sécurité.

## Ce qui n'est jamais fait

- Aucune donnée n'est envoyée au développeur ni à un tiers.
- Aucune publicité, aucun identifiant publicitaire, aucune mesure d'audience.
- Aucune vente ni aucun partage de données.

## Conservation et suppression

- La copie locale et les identifiants restent sur le téléphone jusqu'à la déconnexion (Réglages → Se déconnecter) ou la désinstallation de l'appli, qui les effacent.
- Ils sont exclus des sauvegardes Android et des transferts vers un nouveau téléphone.
- Pour Contacts MyOwn, la déconnexion retire le compte « MyOwn » : Android efface alors ses contacts du téléphone. Rien n'est supprimé sur le serveur.
- Les données sur votre serveur relèvent de votre serveur et de la personne qui l'administre, pas de ces applis.

## Autorisations demandées

| Autorisation | Appli | Pourquoi |
|---|---|---|
| Internet, état du réseau | Toutes | Parler à votre serveur ; synchroniser quand le réseau revient |
| Notifications | Toutes | Rappels (Agenda, Tâches) ; modification d'une note suivie (Notes) ; accès au serveur refusé, à renouveler (Contacts) |
| Alarmes exactes, démarrage du téléphone | Agenda, Tâches | Faire sonner les rappels à l'heure, les reprogrammer après un redémarrage |
| Service au premier plan (synchronisation) | Notes | « Suivi en direct » d'une note partagée, lancé par vous, arrêté au bout de 3 heures |
| Lecture et écriture des contacts, réglages de synchronisation | Contacts | Ranger les contacts de votre serveur dans le carnet du téléphone, sous le compte « MyOwn » |

## Enfants

Les applis ne s'adressent pas spécifiquement aux enfants et ne collectent rien sur eux.

## Modifications

Toute modification de cette politique est publiée ici, avec sa date. L'historique est public : <https://github.com/Pavliin/myown-android-core/commits/master/CONFIDENTIALITE.md>.

## Contact

Questions et signalements : <https://github.com/Pavliin/myown-android-core/issues>, ou l'adresse de contact indiquée sur la fiche de l'appli dans le store.

---

## Privacy policy (English)

This policy covers the four MyOwn Android apps: MyOwn Agenda (`app.myown.agenda`), MyOwn Tasks (`app.myown.taches`), MyOwn Notes (`app.myown.notes`) and MyOwn Contacts (`app.myown.contacts`). Last updated: 28 December 2026.

- **No data is collected by the developer.** There are no ads, no analytics, no crash reporting and no third-party SDK that would collect data.
- **Your data only travels between your phone and the server you chose**: your Nextcloud, or another CalDAV/CardDAV server. This covers your calendars, events, tasks, notes, shares and the contacts of the app's own "MyOwn" account. Connections use HTTPS.
- **Email addresses** (Agenda): your account's address is read from your server, to recognise your invitations, and kept on the phone. Guests' addresses are saved in the event, on your server, which sends the invitations itself.
- **Credentials** (server address, user name, app password or password) are stored on the phone, encrypted with an Android Keystore key, and sent only to your server to authenticate. With Nextcloud, you sign in through your browser and the app never sees your password.
- **MyOwn Contacts** only reads and writes the contacts of its own "MyOwn" account. Contacts from other accounts (Google, SIM card, other apps) are never read or sent.
- **Retention**: the local copy and credentials stay on the phone until you sign out or uninstall the app. They are excluded from Android backups and device transfers. Nothing is deleted on your server.
- **Permissions**: internet and network state (talk to your server); notifications (reminders, changes to a followed note, server access refused in Contacts); exact alarms and boot completed (on-time reminders); data-sync foreground service (Notes "live follow", started by you, stops after 3 hours); contacts and sync settings (Contacts app only).
- **No data is sold or shared.** The apps are not directed at children.
- **Contact**: <https://github.com/Pavliin/myown-android-core/issues>, or the contact address shown on the store listing.
