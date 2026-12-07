# Migration WheelLog → Xtremwheel EUC

## Ce qui a changé
| Élément | Avant | Après |
|---|---|---|
| Nom affiché | WheelLog | Xtremwheel EUC |
| `applicationId` / namespace | `com.cooper.wheellog` | `com.xtremwheel.euc` |
| Module partagé | `com.wheellog.shared` | `com.xtremwheel.euc.shared` |
| Classe Application | `WheelLog` | `XtremwheelApp` |
| Actions d'intents internes | `com.cooper.wheellog.*` | `com.xtremwheel.euc.*` |
| Dossier des logs | `Download/WheelLog/` | `Download/XtremwheelEUC/` |
| Version | 3.2.10b (130) | 1.0.0 (1) |
| Thème Wear OS | `Theme.WheellogAndroid` | `Theme.XtremwheelEUC` |

Le code des protocoles BLE (`utils/*Adapter*`, `BluetoothService`, `WheelData`) n'a **pas** été modifié
(hors renommage du package).

## À savoir avant de publier
1. **Nouvelle application Android.** L'`applicationId` ayant changé, Xtremwheel EUC s'installe à côté de
   WheelLog et ne récupère ni ses réglages ni sa base de données. Les anciens logs restent dans
   `Download/WheelLog/`.
2. **Politique de confidentialité et CGU.** Le texte de première ouverture (`private_policy` dans
   `res/values*/strings.xml`) et `utils/AppLinks.kt` pointent encore vers le projet d'origine.
   Publiez vos propres pages et remplacez ces liens. L'app collecte la localisation (logs GPS).
3. **Intégrations tierces liées à l'ancien identifiant** : Garmin ConnectIQ (`BETA_APP_ID` /
   `STABLE_APP_ID`), Pebble, Samsung Gear (`res/xml/sapservices.xml`). Elles fonctionnent avec les
   widgets/applis de montre de WheelLog ; pour des versions Xtremwheel, il faut publier vos propres
   applications de montre et changer ces identifiants.
4. **Signature.** `debug.keystore` est celui du dépôt d'origine. Créez votre propre clé de release
   et gardez-la en lieu sûr (Play App Signing recommandé).
   Renseignez-la dans `keystore.properties` à la racine (voir `signing.gradle`) : le téléphone et la
   montre doivent être signés avec la même clé (Data Layer, mise à jour de l'app montre embarquée).
5. **Traductions.** Seul le nom a été remplacé ; relisez les chaînes si vous voulez un ton propre.

## Logo
Le logo « X » (`store/logo-x-source.jpg`) est utilisé pour l'icône, le splash, le filigrane du fond d'écran
(`drawable-nodpi/x_watermark.png`), le logo « À propos » / confidentialité (`x_logo.png`) et la montre Wear OS.
Pour le modifier : remplacez le fichier source puis relancez `python3 store/generate_icons.py` depuis la racine du projet.
Le dossier `store/` contient aussi l'icône 512 px et le visuel de présentation 1024×500 pour le Play Store.

## Langue
- `res/values/strings.xml` est désormais le fichier **français complet** (693 textes) et la langue par défaut. Les autres langues de WheelLog ont été retirées : l'app s'affiche en français sur tous les téléphones.
- Le réglage « English » a été retiré. L'anglais d'origine est conservé pour référence dans `store/i18n-original/`.
- Textes en dur traduits (écrans Compose, carte, toasts Garmin / Gear / Wear OS).
- Le réglage « statistiques Yandex » a été retiré : le code d'analyse est désactivé dans cette version, rien n'est envoyé.
- Pour ajouter une langue : créez `res/values-xx/strings.xml` et traduisez depuis `values/strings.xml`.
