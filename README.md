# Xtremwheel EUC

Application Android de télémétrie et de suivi pour monoroues électriques (EUC) : vitesse, batterie,
température, puissance, alarmes, journaux CSV avec GPS, trajets, montres connectées.

> Xtremwheel EUC est un fork de [WheelLog.Android](https://github.com/Wheellog/Wheellog.Android),
> distribué sous licence **GNU GPL v3** (voir [LICENSE](LICENSE)).

## Marques prises en charge

Les protocoles Bluetooth Low Energy d'origine sont conservés à l'identique :
Begode / Gotway, Kingsong, InMotion (V1 et V2), Ninebot / Ninebot-Z, Veteran / Leaperkim, Nosfet.

## Nouveautés par rapport à WheelLog

- Nouvelle identité : nom **Xtremwheel EUC** et logo « X » (icône adaptative, monochrome Android 13+, Wear OS, notification, splash, filigrane en fond d'écran, écran « À propos » et confidentialité). Sources et générateur dans `store/`.
- Nouveau design : thème bleu nuit / cyan, fonds en dégradé, boutons arrondis, splash redessiné.
- Identifiant d'application `com.xtremwheel.euc` (module partagé : `com.xtremwheel.euc.shared`).
- Journaux enregistrés dans `Download/XtremwheelEUC/`.
- Application **entièrement en français** (menus, réglages, notifications, messages) : le français est la langue par défaut et unique, quelle que soit la langue du téléphone.
- Retrait des liens de don, de communauté et de financement du projet d'origine.
- **Module GPS complet** (suivi en direct, carte, historique, relecture, export GPX) — voir ci-dessous.
- **Actions tactiles configurables** (simple tap, double tap, appui long) sur le téléphone et la montre,
  dont le **bridage législation 25 km/h** — voir ci-dessous.
- **Météo en direct géolocalisée** sur l'écran principal et la montre (option) — voir ci-dessous.
- **Thèmes à fond animé** (Carbone, Fusion, Glacier, Inferno, Batman, Noir et or, MCWheeler…) sur le téléphone et la montre ; le thème
  AJDM hérité de WheelLog a été retiré — voir ci-dessous.
- **Commandes vocales** (bridage 25 km/h, phare, klaxon) avec mots-clés personnalisables, écoute au
  geste ou permanente pendant la session — voir ci-dessous.
- **Questions vocales avec réponse parlée** (batterie, PWM, vitesse, tension, distance, météo, état
  du bridage), analysées sur le téléphone, sans serveur — voir ci-dessous.
- **App montre Wear OS incluse dans l'APK téléphone** : détection au démarrage, mise à jour de la
  montre en un geste, assistant de première installation — voir ci-dessous.

## Module GPS

- **Suivi en temps réel** : un tracker unique (`gps/GpsTracker.kt`) fournit position, vitesse GPS, cap et
  altitude sur un thread dédié (l'interface n'est jamais bloquée). Relevé toutes les secondes ; le GPS
  s'arrête dès que ni l'enregistrement ni la carte n'en ont besoin.
- **Carte en direct** (menu ⋮ › *Carte en direct*) : position et orientation (flèche), tracé en cours,
  vitesse GPS / roue, distance, altitude, état du signal. Centrage automatique ; un geste sur la carte
  passe en manuel, le bouton cible recentre. L'entrée du menu ⋮ (icône et texte), le panneau
  d'informations, la flèche, le tracé et le bouton de recentrage prennent la couleur du thème actif,
  comme la carte de relecture (`map/MapTheme.kt`). Le menu ⋮ a un fond sombre au lieu du popup blanc.
- **Habillage HUD de la carte** (source33) : fond de carte **sombre aux couleurs du thème** par défaut
  (`map/MapStyle.kt` : mêmes tuiles OpenStreetMap et même cache, cartes hors ligne comprises, avec un
  filtre de couleurs — inversion de la luminosité en gardant les teintes, désaturation, teinte de
  l'accent ; libellés agrandis sur écrans haute densité). Bouton *Style de la carte* : sombre au thème,
  nuit (anthracite) ou standard. **Marqueur de position au logo X** dans un anneau lumineux, avec un
  chevron de direction (aussi sur la carte de relecture). Panneaux, boutons octogonaux biseautés,
  boutons de zoom, pastilles d'état, tracé lumineux et fenêtres de choix sombres assortis aux blocs
  de l'écran de conduite (`map/MapHud.kt`). La carte s'ouvre en vue rapprochée (zoom 17,5) sur la
  dernière position connue, même ancienne, sans attendre le GPS ; la position est mémorisée en quittant.
- **Fond de carte fiable sur téléphone réel** (`map/OsmConfig.kt`) : tuiles OpenStreetMap mises en cache
  dans les dossiers privés de l'application sur toutes les versions d'Android (aucune permission de
  stockage, pas d'ancien chemin externe hérité), User-Agent explicite, permission `ACCESS_NETWORK_STATE`.
  Téléchargeur de tuiles avec délais (`map/FastTileDownloader.kt`) : celui d'osmdroid n'en a aucun, et
  sur un réseau dont l'IPv6 est annoncé mais ne passe pas (box avec IPv6 cassé), chaque tuile restait
  bloquée plusieurs minutes sur l'adresse IPv6 : carte grise sur téléphone réel, alors que l'émulateur
  (sans IPv6) fonctionnait. Avec un délai de connexion de 2 s, Android bascule en IPv4 et mémorise la
  route : la carte se remplit en quelques secondes.
  Si aucune tuile n'arrive, le panneau l'indique (pas de réseau, ou accès réseau de l'application
  bloqué / économiseur de données).
- **Diagnostic Logcat** : filtrer sur le tag `XwMap` (aussi en version release) : dossier de cache et
  droit d'écriture, type de réseau, puis toutes les 5 s pendant 30 s le nombre de tuiles affichées /
  manquantes. En version debug, le tag `OsmDroid` détaille chaque téléchargement de tuile.
- **Enregistrement** : les points GPS sont ajoutés aux journaux CSV (format inchangé, compatible avec les
  anciens trajets et electro.club). En cas de perte de signal, les champs GPS restent vides au lieu de
  répéter la dernière position. Le service d'enregistrement passe au premier plan (type *location*)
  pour continuer écran éteint.
- **Historique** : la page *Trajets* liste les trajets (date, durée, distance, vitesses max, PWM,
  consommation). Les trajets sans GPS ont aussi leurs statistiques ; sans compteur roue, la distance GPS
  est utilisée.
- **Relecture** : *Voir la carte* affiche le tracé complet, les statistiques et une barre de lecture
  (lecture/pause, défilement) avec l'heure, la vitesse, la batterie et la distance du point affiché.
- **Export GPX** : menu d'un trajet › *Exporter en GPX* (Strava, Komoot, OsmAnd…), avec les données roue
  en extensions (`utils/GpxExporter.kt`).
- **Parcours enregistrés depuis la carte** (`rides/`) :
  - bouton rouge en bas à gauche de la carte : *Démarrer*, puis panneau compact avec l'état
    (enregistrement / pause), la durée, la distance, la moyenne (temps en mouvement), la vitesse max et le
    nombre de repères. Boutons *Repère* (drapeau à la position actuelle), *Pause / Reprise*, *Arrêter*
    (nommer puis enregistrer, continuer ou supprimer) ;
  - enregistrement fiable écran éteint : service de premier plan de type *location*
    (`RideRecorderService`) avec notification et actions (pause, repère, arrêt). Il démarre depuis la
    carte visible, la localisation « pendant l'utilisation » suffit donc. Les points sont horodatés et
    filtrés (précision ≤ 30 m, pas ≥ 3 m, saut impossible ignoré). Ils contiennent vitesse GPS, altitude
    et, si une roue est connectée, vitesse roue, PWM, batterie et tension. Ils sont écrits au fil de l'eau
    dans `files/rides/<id>.csv` : après un arrêt brutal, le parcours est récupéré et marqué « (récupéré) » ;
  - une pause coupe le tracé : pas de ligne droite ni de distance pendant la pause ;
  - suivi auto du pilote ; un geste libère la caméra, qui reprend le suivi 20 s après le dernier
    toucher (ou tout de suite via le bouton cible) ;
  - couleur du tracé (bouton palette) : thème, vitesse (vert → rouge à 45 km/h) ou PWM (20 → 85 %),
    avec légende ;
  - *Mes parcours* (bouton liste sur la carte) : historique du plus récent au plus ancien. Un parcours
    s'ouvre sur une carte avec le tracé coloré, le départ (vert), l'arrivée (rouge) et les repères, plus
    les statistiques : distance, durée, moyenne, max, et au toucher le temps en mouvement, le dénivelé
    +/−, l'altitude min/max, le max roue, le PWM max, la batterie, les repères et les points. Export GPX
    (un `trkseg` par portion entre pauses, repères en `wpt`), renommer, supprimer ;
  - dialogue d'arrêt : le parcours est gelé tant que le choix n'est pas fait (ce qui est enregistré
    = ce qui est affiché) ; « Continuer » reprend sans couper le tracé ;
  - filtre des sauts GPS à 120 km/h ; vitesse roue prioritaire (si une roue est connectée) pour la
    vitesse max (« Max roue ») et le temps en mouvement (une roue à l'arrêt ne compte plus la dérive
    du GPS) ;
  - un seul historique : *Mes parcours* a deux onglets, *Parcours GPS* et *Journaux roue* (les
    trajets CSV de la page Trajets, avec leur menu habituel) ; la page Trajets a un lien vers
    *Mes parcours*. La roue et le journal CSV enregistrés pendant un parcours sont notés dans son
    résumé : menu *Journal roue* dans la fiche du parcours ;
  - graphique dans la fiche d'un parcours : vitesse, PWM, batterie ou altitude selon la distance ;
    toucher / glisser sur la courbe place un repère blanc sur la carte et affiche distance, heure et
    valeur ; *Masquer* libère la carte ;
  - *Partager une image* (fiche d'un parcours) : carte recadrée sur le tracé + carte de statistiques
    aux couleurs du thème, aperçu puis partage (PNG) ;
  - *Statistiques et entretien* (icône dans *Mes parcours*) : totaux semaine (du lundi) / mois /
    année / tout, records (plus long, plus rapide, plus longue durée, plus gros dénivelé ; toucher =
    ouvrir le parcours), kilomètres par roue, rappels d'entretien (nom, tous les N km, une roue ou
    toutes ; *Fait* remet à zéro ; appui long = supprimer). Un bandeau dans *Mes parcours* signale
    les entretiens à faire. Compté sur les km des parcours enregistrés ;
  - *Cartes hors ligne* (menu de *Mes parcours*) : le cache des tuiles vues passe à 400 Mo et sert
    sans réseau ; import de fichiers de carte `.mbtiles` / `.sqlite` / `.zip` / `.gemf` (copiés
    dans le dossier osmdroid privé, lus par le fournisseur de tuiles standard avant tout
    téléchargement), suppression, vidage du cache. Pas de téléchargement de zones depuis
    tile.openstreetmap.org : le règlement OSM l'interdit et osmdroid le bloque pour cette source.
- **Permissions** : la localisation « pendant l'utilisation » suffit. « Toujours autoriser » est proposé à
  part, en option, pour un démarrage automatique de l'enregistrement quand l'application est en
  arrière-plan.

## Actions tactiles (téléphone + Wear OS)

Réglages : *Paramètres › Application › Actions tactiles (écran principal et montre)*.

| Geste | Par défaut | Actions possibles |
|---|---|---|
| Simple tap | Klaxon si l'ancien « bip au toucher » était actif, sinon aucune | Aucune · Bridage 25 km/h · Phare · Klaxon |
| Double tap | Bridage 25 km/h | idem |
| Appui long | Aucune (le téléphone garde le remplacement des blocs d'info) | idem |

- Un double tap ne déclenche jamais l'action du simple tap ; l'appui long est ignoré s'il prolonge un
  double tap. Si aucune action n'est réglée sur le double tap, le simple tap part sans délai.
- **Montre** : elle envoie le geste, le téléphone exécute l'action réglée dans *ses* paramètres et renvoie
  le résultat (vibration + message). Une seule configuration pour les deux appareils.
- **Bridage législation 25 km/h** (`utils/SpeedLimiter.kt`) : à l'activation, la vitesse max actuelle de la
  roue est sauvegardée (par roue, avant tout envoi) puis 25 km/h est envoyé ; au déclenchement suivant,
  la valeur d'origine est restaurée. Après un redémarrage, une roue restée à 25 km/h n'écrase jamais la
  valeur normale. Roues compatibles : Begode, Kingsong, InMotion V1/V2. Indication « 🔒 25 km/h » dans la
  notification tant que le bridage est actif.
  Tant que le bridage est actif, le déclenchement suivant (geste ou voix) restaure **toujours** la
  valeur sauvegardée, quelle que soit la vitesse max renvoyée par la roue (arrondi, mph, trame en
  retard) ; seul un réglage manuel de la vitesse max dans les réglages de la roue annule l'état.
  Deux déclenchements à moins de 1,5 s sont comptés comme un seul. Journal : balise `[limiter]`.
  **Sécurité — bridage différé** : au-dessus de 20 km/h, la demande est mise **en attente** (message
  « Bridage en attente : il s'appliquera sous 20 km/h », triple vibration courte, « ⏳ 25 km/h » dans
  la notification). La vitesse est surveillée toutes les 0,5 s et le bridage part tout seul dès que
  la roue passe sous 20 km/h, avec vibration et annonce vocale (ou message si la voix est coupée) ;
  la montre est prévenue si la demande venait d'elle. Un nouveau geste ou commande vocale annule
  l'attente ; elle est aussi annulée si la roue se déconnecte ou au bout de 30 min. Le débridage
  n'est jamais différé (relever la limite est sans danger).
- **Phare** : commande d'éclairage existante de chaque protocole (Begode, Kingsong, InMotion V1/V2,
  Veteran) ; le message indique le nouvel état (allumé, éteint, clignotant, croisement/route).
- **Klaxon** : bip de la roue ou du téléphone selon les réglages existants.
- Aucune commande n'est envoyée si la roue est déconnectée ou ne prend pas la fonction en charge
  (message discret, pas de plantage).

> Installez les deux APK (téléphone **et** montre) : la montre utilise les nouveaux messages de gestes.

## Commandes vocales

Réglages : *Paramètres › Application › Commandes vocales*.

- **Trois commandes** : bridage 25 km/h, phare, klaxon. Elles passent par les mêmes fonctions que les
  actions tactiles (`utils/TapActions.kt`) : roue connectée vérifiée, modèle compatible vérifié, et
  bridage avec mémorisation de la vitesse max d'origine (jamais écrasée par 25 km/h), restaurée au
  déclenchement suivant.
- **Mots-clés modifiables** pour chaque commande, séparés par des virgules. Par défaut :
  « bride, brider, bridage, débride, débrider », « phare, lumière, lampe », « klaxon, klaxonne, bip ».
  Le texte reconnu est normalisé (minuscules, sans accents ni ponctuation) et la correspondance est
  souple : formes dérivées (« bride » reconnaît « brider », « bridé »), une lettre d'écart tolérée sur
  les mots de 6 lettres et plus (« claxon »), mots-clés de plusieurs mots possibles. Si une phrase
  contient plusieurs commandes, la première prononcée l'emporte.
- **Écoute au geste** : choisissez *Écoute vocale (commande)* pour le simple tap, le double tap ou
  l'appui long dans *Actions tactiles*. Le geste lance une écoute unique (« 🎤 Parlez… »). Fonctionne
  aussi depuis la montre (le micro utilisé est celui du téléphone).
- **Écoute permanente** (option) : active uniquement pendant une session, c'est-à-dire roue connectée.
  Elle est portée par un service au premier plan de type micro (`voice/VoiceService.kt`), qui partage
  la notification principale. Relance automatique après chaque phrase ou silence (délai allongé en
  économie de batterie). En cas d'erreur, les relances s'espacent (1 s à 30 s) et l'écoute s'arrête
  après 8 erreurs d'affilée. Arrêt à la déconnexion de la roue (vérifiée toutes les 10 s), à la
  fermeture de l'appli et à l'arrêt du service Bluetooth. Le service ne peut démarrer que si l'appli
  est visible : une roue qui se connecte appli fermée lance l'écoute au retour dans l'appli.
- **Fiabilité** : anti-rebond de 3 s par commande et une seule exécution par phrase ; vibration courte
  de confirmation. La reconnaissance hors ligne est utilisée si le pack français est installé, sinon
  le moteur en ligne. Une écoute qui reste sans réponse est coupée au bout de 12 s.
- **Permission micro** demandée au premier usage (test, interrupteur ou geste). Si le micro est
  refusé, si le moteur est absent ou s'il n'y a pas de réseau, un message s'affiche et l'appli ne
  plante pas.
- *Tester une commande vocale* lance une écoute depuis les réglages.

> Conseil : installez la reconnaissance vocale hors ligne en français (paramètres Google › Voix) pour
> une réponse plus rapide et sans données mobiles.

## Oreillette, casque, intercom

*Réglages › Application › Oreillette, casque, intercom* (`voice/AudioRoute.kt`) :

- **Sortie du son** (voix, réponses, bips d'alarme) :
  - *Automatique* (défaut) : oreillette / intercom Bluetooth « musique » (A2DP, LE Audio) si connecté,
    sinon haut-parleur — imposé au lecteur (`setPreferredDevice`), donc même avec le canal « Alarme »
    qui sinon sonnait aussi sur le haut-parleur ;
  - *Mode appel* : liaison « appel » Bluetooth (SCO / LE Audio, `setCommunicationDevice` ou
    `startBluetoothSco`) pour les intercoms qui ne reçoivent pas la musique ;
  - *Haut-parleur du téléphone*.
- **Micro de l'assistant** : *Oreillette / intercom si connecté* (défaut) ouvre la liaison « appel »
  pendant l'écoute et attend qu'elle soit établie (~1,3 s) avant de lancer la reconnaissance ;
  *Micro du téléphone* garde l'ancien comportement. Avant, l'assistant écoutait toujours avec le
  micro du téléphone.

La liaison « appel » est partagée (écoute, réponse, alarme), refermée 4 s après sa dernière
utilisation, et jamais ouverte pendant un vrai appel. En écoute permanente avec le micro de
l'intercom, l'intercom reste en mode appel tant que l'écoute tourne (musique coupée).
Le klaxon et les sons de connexion gardent le comportement d'Android. Journal : tag `[audio]`.

**Micro de la montre** : quand l'écoute vocale est lancée par un geste fait **sur la montre**, le
micro peut être celui de la montre (choix *Montre*, ou *Automatique* sans oreillette / intercom à
micro). Le téléphone envoie `voice_start` ; la montre confirme (`voice_ack`), ouvre la saisie vocale
de Wear OS (`RecognizerIntent`, français) et renvoie les phrases reconnues (`voice_text|…`), que
`VoiceCommands.handleExternal` traite comme une écoute ponctuelle (commandes, questions, réponse
audible dans la sortie choisie ; l'écoute permanente continue). La montre affiche ce qu'elle a
entendu. Montre sans micro / saisie vocale (`voice_unavailable`) ou app montre ≤ 1.0.4 (pas de
confirmation en 2,5 s) : le téléphone écoute avec son micro (ou celui de l'intercom). App montre
1.0.5 (versionCode 6).
Permission ajoutée : `MODIFY_AUDIO_SETTINGS` (accordée d'office).

## Questions et réponses vocales

Réglages : *Paramètres › Application › Questions et réponses vocales*. Les questions passent par la
même écoute que les commandes (geste *Écoute vocale* ou écoute permanente).

| Question (exemples) | Réponse (exemple) |
|---|---|
| « batterie », « combien il me reste de batterie ? » | « Batterie, 72 pour cent. » |
| « pwm », « quel est mon PWM ? » / « pwm max » | « PWM 35 pour cent, maximum 62. » |
| « quelle vitesse ? », « à quelle vitesse je roule ? » | « 24 kilomètres heure. Maximum 41. » |
| « vitesse max », « vitesse moyenne » | « Vitesse max, 41 kilomètres heure. » |
| « quelle tension ? », « voltage » | « Tension, 84,2 volts. » |
| « quelle distance ? », « combien de kilomètres » | « 12,4 kilomètres parcourus. » (trajet en cours) |
| « quelle météo ? », « quelle température ? » | « Couvert, 12 degrés. » |
| « bride active ? », « état de la bride » | « Bridage 25 activé. » |
| « autonomie », « il me reste combien de km ? », « conso restante » | « Autonomie estimée, environ 31 kilomètres, en gardant 10 pour cent de réserve. » |
| « consommation », « conso » | « Consommation, 2 pour cent par kilomètre, environ 36 wattheures par kilomètre. » |
| « temps de trajet », « depuis combien de temps je roule ? » | « 1 heure 12 de roulage. » |
| « température de la roue », « ça chauffe ? » | « Roue, 42 degrés. Maximum 55. » |
| « puissance » | « Puissance, 1250 watts. » (« Récupération… » au freinage) |
| « bilan », « résumé » | « 12,4 kilomètres, 1 heure 12, moyenne 19, batterie 72 pour cent, autonomie environ 31 kilomètres. » |

- **Autonomie** (`VoiceQueries.pctPerKm` / `rangeKm`) : batterie restante moins une réserve de
  10 %, divisée par la consommation en % par km. Consommation retenue : celle de la sortie en cours
  dès 2 km et 2 % consommés (mélangée progressivement à la valeur mémorisée jusqu'à 8 km), sinon la
  consommation mémorisée des sorties précédentes, sinon la capacité batterie des réglages de la roue
  avec 20 Wh/km (« Estimation approximative. »). `voice/RangeLearner.kt` mémorise par roue (MAC) la
  consommation de la sortie, une fois par minute de roulage (minuteur existant de WheelData), dès
  5 km et 4 % consommés. Journal : balise `[range]`. Le % de batterie de beaucoup de roues dépend
  de la tension (il baisse sous l'effort) : l'estimation reste indicative.

- **100 % local** : texte normalisé (minuscules, sans accents ni ponctuation, lettres épelées
  recollées : « p w m ») puis règles de mots-clés dans `voice/VoiceQueries.kt`. Aucune requête
  réseau ni IA externe. Reconnaissance hors ligne utilisée si le pack français est installé, et voix
  de synthèse française installée sur le téléphone choisie en priorité.
- **Données** : lues en un seul endroit (`voice/VoiceData.kt`) à partir des valeurs déjà affichées
  (WheelData, cache météo, état du bridage), sans rien envoyer à la roue. Unités de l'appli
  respectées (km/h ou mph, °C ou °F). Si une donnée manque : « Roue non connectée. »,
  « Météo indisponible. », « Météo désactivée. ».
- **Cohabitation avec les commandes** : phare et klaxon partent dès les premiers mots reconnus. Le
  bridage et les questions attendent la fin de la phrase, pour que « bride active ? » donne l'état
  sans basculer la bride et que « vitesse max » ne réponde pas « vitesse ». « Active la bride » reste
  une commande.
- **Réglages** :
  - questions vocales activées ou non ;
  - réponses parlées activées ou non (sinon la réponse s'affiche en message) ;
  - débit de parole de 0,7 à 1,6 (1,0 = normal) ;
  - volume des réponses de 10 à 100 %, propre au TTS (le volume système n'est pas modifié) ;
  - sortie audio : *Média* (défaut, la plus forte et la plus nette, réglée par les touches de
    volume), *Guidage GPS* ou *Alarme* (très fort, passe même en mode silencieux) ;
  - amplification de 0 à 12 dB (6 dB par défaut), avec limiteur anti-saturation ;
  - silence en écoute permanente (réponses affichées sans voix) ; un geste *Écoute vocale* rend
    quand même la réponse suivante audible ;
  - bouton *Tester la voix*.

  Ils sont relus avant chaque phrase.
- **Lecture** (`voice/VoiceSpeaker.kt`) :
  - un seul moteur TextToSpeech pour toute l'appli ;
  - la phrase est synthétisée dans un petit fichier WAV (cache), puis lue par le lecteur de l'appli
    sur la sortie choisie, avec amplification (LoudnessEnhancer). En secours, lecture directe par
    le moteur ;
  - le micro de la reconnaissance est relâché avant chaque réponse : le téléphone quitte le mode
    « appel », qui rendait le son faible et grésillant (surtout en Bluetooth) ;
  - la musique est baissée pendant la réponse ;
  - une nouvelle réponse remplace la précédente, sans chevauchement ;
  - anti-doublon : 3 s par question et 4 s pour une phrase identique ;
  - l'écoute permanente attend la fin de la réponse avant de reprendre, pour ne pas s'entendre ;
  - moteur libéré (`shutdown()`) à l'arrêt du service d'écoute, à la fermeture de l'appli ou après
    2 min sans usage.

## Météo en direct

Réglages : *Paramètres › Application › Écran principal › Afficher la météo* (désactivée par défaut).

- **Affichage compact** : icône (soleil, nuages, pluie, neige, brouillard, vent, orage) + température dans
  l'unité choisie (°C/°F), et le vent (km/h ou mph) s'il reste de la place. Sur le téléphone, la météo
  occupe le coin libre en haut à gauche du cadran ; sur la montre, elle s'ajoute à la ligne de l'heure
  (« 15:50 · ☀️ 18°C »). Rien n'est décalé ; le texte rétrécit si la place manque.
- **Position** : réutilise la position GPS déjà connue de l'application (tracker GPS, dernière position
  du système, dernière position enregistrée). Aucun suivi GPS supplémentaire n'est lancé.
- **Source** : [Open-Meteo](https://open-meteo.com) (gratuit, sans clé), requête asynchrone.
- **Rafraîchissement** : au démarrage, puis toutes les 15 minutes ou après 5 km parcourus. Le bouton
  *Actualiser la météo* (sous l'option) force une mise à jour.
- **Hors-ligne** : le dernier résultat est gardé en cache avec son heure. Après 30 minutes sans mise à
  jour, il est affiché atténué avec son âge (« ⏱ 45 min » sur le téléphone, « ⏱ » sur la montre).
- **Option désactivée** : le bloc est masqué partout et aucune requête réseau n'est faite.

## Thèmes

Réglage : *Paramètres › Application › Thème*. Le changement s'applique tout de suite (sans
redémarrage) et la montre suit automatiquement.

| Thème | Fond |
|---|---|
| Xtremwheel (origine) | Fond d'origine, inchangé |
| Carbone | Carbone, anneau cyan / orange |
| Fusion | Métal, anneau orange |
| Glacier | Métal, anneau bleu |
| Inferno | Carbone, anneau rouge |
| Batman (noir et rouge) | Armure carbone noire, emblème et circuits rouges ; cadran rond gradué sur la montre |
| Noir et or | Carbone noir, cadre et emblème ailé dorés ; anneaux dorés sur la montre |
| MCWheeler (noir et or) | Logo « MC Wheelers – La wheel c'est la vie », carbone noir et cadre en or brossé ; cadran rond doré sur la montre |

- **Fonds animés** (`shared/.../theme/AnimatedThemeBackground.kt`) : lueur qui « respire » sur l'emblème X
  (cyan et orange en alternance pour Carbone) et reflet qui fait lentement le tour de l'anneau. Un
  voile sombre garde la télémétrie lisible. Le fond est posé derrière les écrans : aucune vue ni
  disposition n'est modifiée.
- **Thème Batman** : lueur rouge resserrée qui bat sur les yeux de l'emblème (téléphone et montre),
  braises rouges qui montent lentement (22 sur le téléphone, 10 sur la montre, positions tirées une
  fois), reflet tournant sur les graduations du cadran montre (pas sur le téléphone : l'image n'a pas
  d'anneau). Ces options sont des paramètres de `ThemeSpec` (`phoneSweep`, `watchEmblemY`,
  `glowScale`, `embers`) dont les valeurs par défaut gardent les autres thèmes à l'identique. Images :
  `theme_bg_batman.jpg` (720×1290) et `watch_bg_batman.jpg` (480×480). Valeur du thème : 6.
- **Thème Noir et or** (valeur 7) : mêmes options que Batman. Lueur dorée sur l'emblème ailé
  (téléphone) et au centre du cadran (montre), reflet sur le grand anneau doré de la montre,
  paillettes dorées qui montent. Images : `theme_bg_gold.jpg` et `watch_bg_gold.jpg`.
- **Thème MCWheeler** (valeur 15 ; la 14, ancien thème Sang, reste inutilisée) : images de
  l'utilisateur (« theme image/mcwheel ») mises à 720×1555 (proportions d'origine) et 480×480 :
  `theme_bg_mcwheeler.jpg`, `watch_bg_mcwheeler.jpg`. Or brossé `#D9B66A`, lueur sur le logo en haut
  (téléphone et montre), reflet sur l'anneau doré de la montre, paillettes d'or.
- **Indicateur de page** (bas de l'écran principal) : couleur du thème actif.
- **Habillage de l'écran principal** (`theme/ThemeSkin.kt`, thèmes animés uniquement) : barre du haut et
  blocs d'info dans des cadres biseautés à bord lumineux (couleur du thème, cyan/orange en
  alternance pour Carbone), chiffres effet métal chromé en italique sport avec halo, arc du compteur
  en dégradé d'accent avec halo et cerclages métalliques. Chaque bloc d'info a son icône lumineuse
  (éclair, compteur, chrono, drapeau, repère, route, batterie, thermomètre, PWM, courant, puissance ;
  petit triangle pour les valeurs max), le texte se plaçant à droite de l'icône. Les positions et tailles ne changent pas ;
  les couleurs d'alerte (PWM, vitesse d'alarme, valeur négative) restent prioritaires. Les cadres
  sont rendus une fois et mis en cache (pas de coût par image).
- **Économie** : environ 25 images/s sur le téléphone et 15 sur la montre, arrêt complet en
  arrière-plan, écran éteint ou montre en veille ; image fixe si l'économiseur de batterie est actif
  ou si les animations système sont désactivées.
- **Montre** : le thème est envoyé avec la configuration des pages et mémorisé sur la montre ; il
  s'affiche donc dès le lancement, même avant la reconnexion au téléphone.
- **Menu Paramètres aux couleurs du thème** (`ui/theme/SettingsTheme.kt`) : les réglages reprennent
  l'accent du thème actif (cyan Xtremwheel, cyan/orange Carbone, orange Fusion, bleu Glacier, rouge
  Inferno et Batman, or Noir et or) et changent de couleur en direct. Fond sombre translucide laissant deviner le fond animé,
  barre du haut avec liseré lumineux, groupes en cartes arrondies à bord dégradé (titre en capitales
  et chevron pour replier), icônes dans des pastilles teintées, interrupteurs neutres quand ils sont
  désactivés, curseurs et boîtes de dialogue harmonisés. Les réglages hors groupe s'affichent en
  tuiles. Aucune option ni comportement n'a changé.
- Le thème AJDM de WheelLog a été supprimé (styles, couleurs, police, icônes, alias d'icône). Une
  installation qui l'utilisait repasse automatiquement sur le thème d'origine.
- **Icône de l'application** : icône adaptative (fond, X néon, calque monochrome pour les icônes à thème
  d'Android 13+) déclarée en `icon` et `roundIcon` sur l'application et sur l'unique entrée du lanceur
  (`OriginalIconAlias`). L'état de cette entrée n'est réécrit que s'il a été forcé par une ancienne
  version (sinon certains lanceurs, ZTE/Nubia, MIUI, One UI, rechargent ou remplacent l'icône).
  Le lanceur ZTE/Nubia MiFavor garde à vie l'icône qu'il a enregistrée pour un nom de paquet, même
  après désinstallation : `com.xtremwheel.euc.debug` y restait avec l'ancienne icône WheelLog alors
  que l'APK contenait bien la nouvelle (vérifié : le même APK sous un autre paquet affichait le X).
  La version debug utilise donc désormais le suffixe `.dev` (`com.xtremwheel.euc.dev`, téléphone et
  montre). Le paquet définitif `com.xtremwheel.euc` affiche bien la nouvelle icône.

## Application montre Wear OS : installation et mises à jour

L'APK montre est **embarqué dans l'APK téléphone** (`assets/wear/xtremwheel-wear.apk`, copié à chaque
build par la tâche Gradle `embedWearApk<Variante>` depuis `:wearos`) : un seul fichier à télécharger.

- **Au démarrage** (5 s après, en arrière-plan, une fois par lancement) le téléphone interroge le
  Data Layer : `NodeClient` (montre connectée ?), `CapabilityClient` (capacité `xtremwheel_wear_app`
  déclarée dans `wearos/src/main/res/values/wear.xml`), puis une requête `MessageClient.sendRequest`
  `/xw/wear/version` à laquelle la montre répond son `versionCode`. Si l'app montre est absente ou
  plus ancienne, une boîte de dialogue le propose (*Plus tard* : 1 jour pour une mise à jour, 7 jours
  pour une première installation ; *Ne plus demander* pour la première installation, jusqu'à la
  prochaine version montre). Rien ne s'affiche sans montre ni sans Wear OS sur le téléphone.
- **Réglages › Préférences montre › Application montre Wear OS** : état de la montre, bouton
  *Mettre à jour la montre* (ou *Réinstaller*), première installation, version incluse.
- **Mise à jour** (app montre déjà présente) : le téléphone ouvre l'app montre, puis envoie l'APK par
  `ChannelClient` (`/xw/wear/apk` : taille sur 8 octets puis le fichier, avec progression). La montre
  vérifie qu'il s'agit de son propre paquet, l'enregistre (`files/update/`) et affiche l'écran
  *Mise à jour* : *Installer* ouvre l'installateur système (`FileProvider` + `ACTION_VIEW`, permission
  `REQUEST_INSTALL_PACKAGES` ; si la montre n'a pas d'installateur pour `ACTION_VIEW`, session
  `PackageInstaller`). Si l'autorisation « installer des applis » manque, son réglage s'ouvre d'abord.
  Si l'écran ne peut pas s'afficher tout de suite, il est proposé à la prochaine ouverture de l'app montre.
- **Première installation sans fil (recommandée)** : *Installer sur la montre (sans fil)* ouvre un
  assistant qui installe l'app montre lui-même par le **débogage sans fil** de la montre (Wear OS 3+),
  sans Play Store ni appli tierce. Le téléphone trouve la montre sur le Wi-Fi (mDNS
  `_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp`, en suivant les ports qui disparaissent), s'associe
  avec le code à 6 chiffres, se connecte (nouvelles tentatives ~25 s, le port change à chaque
  activation), envoie l'APK embarqué (`cmd package install -r -S`), ouvre l'app sur la montre et coupe
  le débogage sans fil (case cochée par défaut). Clé RSA et certificat du téléphone dans
  `files/adb/` (l'association reste valable). Saisie manuelle IP/ports en secours (Wear OS 2 : port 5555).
  **Le Bluetooth de la montre doit être coupé pendant l'installation** : relié au téléphone en
  Bluetooth, Wear OS coupe son Wi-Fi en veille et le débogage sans fil se ferme (ports refusés, code
  refusé). L'assistant l'affiche en tête des consignes. Validé sur une vraie montre le 06/12/2026.
  Le bouton *Associer et installer* s'active dès que les 6 chiffres sont tapés ; si l'écran du code
  n'est pas encore repéré, il est cherché au clic (20 s). La découverte réseau est relancée toutes les
  8 s tant que l'écran du code n'est pas trouvé (annonce mDNS parfois manquée par Android).
- **Autre méthode** : Wear OS n'accepte pas d'APK envoyé par le téléphone sans app déjà
  présente (hors Play Store). *Enregistrer l'APK montre sur le téléphone* le copie dans
  Téléchargements (`XtremWheel-montre.apk`, via `MediaStore` sur Android 10+, remplacé à chaque fois) ;
  *Comment l'installer ?* donne 3 étapes avec Wear Installer 2 / Bugjaeger ; *Partager l'APK* l'envoie
  directement à une appli.
- **Conditions** : même `applicationId` (`com.xtremwheel.euc`, `.dev` en debug) et même signature des
  deux côtés. En debug, les deux utilisent `debug.keystore`. En release, créez `keystore.properties`
  à la racine (voir `signing.gradle`, appliqué aux deux modules) ; sans lui, l'APK montre release n'est
  pas signé et n'est **pas** embarqué (avertissement Gradle, l'écran l'indique).
- **À chaque changement de l'app montre, augmentez `versionCode` dans `wearos/build.gradle`** : c'est
  ce numéro que le téléphone compare.

## Compteur de la montre assorti au thème

Synchronisation du thème et des pages : le téléphone les publie dans la Data Layer au démarrage
de l'app et à chaque changement (`XtremwheelApp` → `WearOs.pushPages`), que le bouton montre soit
activé ou non et sans attendre la réponse de la montre au « ping ». La montre les relit à chaque
ouverture (`WearActivity.readCurrentPages`), en gardant la page affichée si la liste n'a pas changé.
Avant, un thème changé quand l'app montre était fermée / en veille, ou sans bouton montre activé,
n'arrivait jamais. App montre 1.0.6 (versionCode 7).

Avec un thème autre que l'origine, le compteur de la montre (`wearos/.../views/MainView.kt`) prend les
couleurs du thème : arc de vitesse en dégradé de l'accent, fond des arcs en voile très transparent
(le fond du thème reste visible), cerclages fins, chiffres métal brossé inclinés avec halo d'accent,
heure et unités à l'accent. Le thème d'origine garde ses couleurs.

## Écran « Trace GPS » de la montre

Page à cocher dans *Réglages › Préférences montre › Pages Wear OS* (« Trace GPS (carte HUD) »).
Tracé du trajet au style HUD, **sans fond de carte** (pas de tuiles à télécharger par la montre,
peu de batterie, lisible d'un coup d'œil) :

- vue orientée dans le sens de la marche, repère N sur le bord, marqueur logo X un peu sous le centre ;
- anneaux de distance en pointillés, échelle et pastille GPS (vert / orange / rouge) en haut ;
- vitesse GPS (chiffres métal) et distance du tracé en bas ; couleurs du thème synchronisé ;
- toucher : zoom 100 m / 300 m / 1 km ; appui long : efface le tracé.

La position est lue **par la montre** (`FusedLocationProvider`, `play-services-location`) : Wear OS
utilise le GPS du téléphone relié en Bluetooth, sinon celui de la montre. Le téléphone en poche écran
éteint n'est donc pas un problème (Android bride le GPS d'une app en arrière-plan). Le suivi ne
tourne que si la page est cochée et l'app montre affichée ; la montre demande l'autorisation de
localisation la première fois. Le tracé reste en mémoire tant que l'app montre tourne.
Code : `wearos/.../trace/TraceTracker.kt` (positions filtrées, distance) et `trace/TraceView.kt` (dessin).
Les pages choisies sont mémorisées sur la montre ; une page inconnue (version plus récente) est ignorée.
Compatibilité : le téléphone envoie la liste complète sous la clé `pages_v2` et, sous l'ancienne clé
`pages`, la liste **sans** Trace (une app montre ≤ 1.0.2 plantait sur ce nom inconnu et ne recevait
alors plus ni le thème ni les pages). App montre 1.0.4 (versionCode 5).

### Fond de carte de l'écran Trace

La montre ne télécharge rien : elle envoie au téléphone (`/xw/map/request`, texte
`lat;lon;m/pixel;taille`) sa position et l'échelle voulue (1,5 fois moins fine que l'écran, image de
480 px). Le téléphone (`companion/WearMapRenderer.kt`, appelé par `WearOs`) assemble les tuiles
OpenStreetMap — cache osmdroid de la carte du téléphone, sinon téléchargement avec le même
User-Agent et mise en cache — applique le style de carte choisi sur le téléphone (`MapStyle`,
sombre teinté au thème par défaut), et renvoie une image WebP de moins de 95 Ko (`/xw/map/image`,
en-tête lat/lon/m-pixel/taille). La montre (`trace/TraceMap.kt`) la décale et la fait tourner
elle-même avec le cap, sous un voile sombre, et n'en redemande une qu'après un déplacement qui
consomme la marge de l'image ou un changement de zoom (au plus toutes les 4 s). Sans téléphone
joignable ni tuiles (hors ligne et pas en cache), l'écran reste en HUD sans fond.
Journal téléphone : tag `[wear-map]`.

### APK montre jamais « test uniquement »

Le bouton *Run* d'Android Studio ajoute `-Pandroid.injected.testOnly=true` : l'APK montre embarqué
était marqué `android:testOnly` et la montre le refusait (`INSTALL_FAILED_TEST_ONLY` par l'assistant
sans fil, transfert Bluetooth interrompu). `wearos/build.gradle` retire désormais cet attribut du
manifeste fusionné (tâche `stripTestOnly<Variante>`, API `SingleArtifact.MERGED_MANIFEST`), et
l'assistant installe avec `cmd package install -t`. Vérification :
`aapt2 dump xmltree --file AndroidManifest.xml app/build/generated/assets/embedWearApkDebug/wear/xtremwheel-wear.apk`
ne doit pas afficher `testOnly`.

## Notification

La notification permanente utilise le logo X : grand logo à gauche (`drawable-nodpi/x_logo.png`),
icône de la barre d'état et bouton de connexion `ic_menu_x_white` / `ic_menu_x_color`
(`ThemeManager`, X atténué hors connexion par `setImageAlpha` dans `NotificationUtil`). La
notification d'enregistrement de parcours a aussi l'icône X.

## Compiler

```bash
./gradlew assembleDebug      # APK de debug (app + wearos)
./gradlew assembleRelease    # APK de release (keystore.properties, voir signing.gradle)
./gradlew test               # tests unitaires (protocoles inclus)
```

Prérequis : JDK 17 ou 21, Android SDK (compileSdk 35). Avec le JDK 25 fourni par les versions récentes
d'Android Studio, l'APK compile mais les tests Gradle 8.13 échouent (« Type T not present ») : utilisez
un JDK 21 pour `./gradlew test`.

APK générés : `app/build/outputs/apk/debug/app-debug.apk` (contient l'APK montre) et
`wearos/build/outputs/apk/debug/wearos-debug.apk`.

## Structure

| Module   | Rôle                                           |
|----------|------------------------------------------------|
| `app`    | Application Android (UI, BLE, protocoles, logs) |
| `wearos` | Application compagnon Wear OS                  |
| `shared` | Code partagé téléphone / montre                |

Fichiers ajoutés par Xtremwheel (module `app`, package `com.xtremwheel.euc`) :

| Fichier | Rôle |
|---|---|
| `gps/GpsTracker.kt` | Source unique de la position GPS en direct et du tracé en cours |
| `map/LiveMapActivity.kt` | Carte en direct |
| `map/MapStyle.kt` | Style du fond de carte (filtre sombre au thème / nuit / standard) |
| `map/MapHud.kt` | Habillage HUD des cartes : panneaux, boutons, marqueur X, fenêtre de choix |
| `map/OsmConfig.kt` | Configuration osmdroid partagée (cache privé, User-Agent, diagnostic `XwMap`) |
| `map/FastTileDownloader.kt` | Téléchargement des tuiles avec délais (bascule IPv6 → IPv4) |
| `map/MapTheme.kt` | Couleurs du thème actif pour les cartes et l'entrée de menu carte |
| `rides/Ride.kt` | Modèle, statistiques, format de fichier et export GPX des parcours (testé) |
| `rides/RideRecorder.kt` | Enregistrement d'un parcours (points, pauses, repères) |
| `rides/RideRecorderService.kt` | Service de premier plan *location* + notification du parcours |
| `rides/RideStore.kt` | Stockage, récupération, renommage, suppression, export des parcours |
| `rides/RideMapUi.kt` | Tracé coloré (thème / vitesse / PWM) et légende |
| `rides/RideListActivity.kt` | *Mes parcours* |
| `rides/RideReviewActivity.kt` | Parcours sur la carte + statistiques + graphique + image à partager |
| `rides/RideChartView.kt` | Courbe vitesse / PWM / batterie / altitude reliée à la carte |
| `rides/RideShareImage.kt` | Image carte + statistiques à partager |
| `rides/RideTotals.kt` | Totaux, records, km par roue, rappels d'entretien (testé) |
| `rides/RideStatsActivity.kt` | Statistiques et entretien |
| `map/OfflineMapsActivity.kt` | Cartes hors ligne (import de fichiers, cache) |
| `companion/WearAppInstaller.kt` | APK montre embarqué : détection, envoi par ChannelClient, copie dans Téléchargements |
| `companion/WearAppActivity.kt` | Écran *Application montre Wear OS* (mise à jour, première installation) |
| `companion/WearAppPrompt.kt` | Proposition au démarrage (non bloquante) |
| `companion/WearAdb.kt` | Débogage sans fil : découverte mDNS, association par code, installation par ADB |
| `companion/WearAdbActivity.kt` | Assistant *Installer sur la montre* (consignes, code, avancement) |
| `wearos/.../update/WearUpdate.kt` | Montre : réception de l'APK, vérification, installateur système |
| `wearos/.../update/WearUpdateActivity.kt` | Montre : écran *Mise à jour* |
| `wearos/.../trace/TraceTracker.kt` | Montre : position (Wear OS) et tracé de l'écran Trace |
| `voice/AudioRoute.kt` | Sortie du son et micro : oreillette / intercom Bluetooth, mode appel, haut-parleur |
| `companion/WearMapRenderer.kt` | Fond de carte de l'écran Trace montre (tuiles → image WebP) |
| `wearos/.../trace/TraceMap.kt` | Montre : demande et réception du fond de carte |
| `wearos/.../trace/TraceView.kt` | Montre : dessin de l'écran Trace GPS au style HUD |
| `signing.gradle` | Signature de release commune téléphone / montre |
| `utils/GpxExporter.kt` | Conversion d'un journal CSV en GPX |
| `utils/SpeedLimiter.kt` | Bridage 25 km/h (sauvegarde / restauration de la vitesse max) |
| `utils/TapActions.kt` | Actions tactiles configurables (téléphone et montre) |
| `weather/WeatherService.kt` | Météo Open-Meteo : position, rafraîchissement, cache |
| `weather/WeatherFormat.kt` | Mise en forme compacte de la météo (icône, température, vent) |
| `ui/theme/SettingsTheme.kt` | Palette et thème Material du menu Paramètres, alignés sur le thème actif |
| `voice/VoiceKeywords.kt` | Normalisation et correspondance souple des mots-clés vocaux |
| `voice/VoiceCommands.kt` | Reconnaissance vocale : écoute ponctuelle / permanente, anti-rebond, actions |
| `voice/VoiceQueries.kt` | Questions vocales : reconnaissance locale et phrases de réponse |
| `voice/VoiceData.kt` | Lecture centralisée des valeurs (roue, météo, bridage) pour les réponses |
| `voice/RangeLearner.kt` | Mémorisation de la consommation par roue pour l'autonomie vocale |
| `voice/VoiceSpeaker.kt` | Synthèse vocale : réglages, file, anti-doublon, focus audio, libération |
| `voice/VoiceService.kt` | Service au premier plan (micro) de l'écoute permanente pendant la session |
| `theme/ThemeBackgrounds.kt` | Pose / pause du fond animé du thème sur le téléphone |
| `shared/.../theme/ThemeSpec.kt` | Liste des thèmes animés et couleurs d'accent (téléphone + montre) |
| `shared/.../theme/AnimatedThemeBackground.kt` | Fond animé commun téléphone / montre |

## Licence et attribution

Code d'origine © les contributeurs de WheelLog.Android, sous GPL v3. Les en-têtes de licence et mentions
de copyright doivent être conservés, et le code source de toute version distribuée doit être mis à
disposition des utilisateurs. Voir [NOTICE_XTREMWHEEL.md](NOTICE_XTREMWHEEL.md) et
[MIGRATION.md](MIGRATION.md).

**Code source de cette version** : https://github.com/xtremtrottcustoms-crypto/xtremwheel-euc
(centralisé dans `utils/AppLinks.kt` : code source, bugs, FAQ, confidentialité, licence ; le projet
d'origine reste crédité via `UPSTREAM_URL`). À chaque nouvel APK publié, mettez à jour le dépôt
avec le code correspondant.

Dans l'appli (*Paramètres › À propos*) : liens « Code source » et « Projet d'origine : WheelLog »,
texte intégral de la GPL v3 embarqué (`app/src/main/assets/LICENSE.txt`, lisible hors ligne) et
mention légale (copyrights, absence de garantie). La fenêtre d'acceptation du premier lancement
renvoie vers [PRIVACY.md](PRIVACY.md) et la licence. Les clés de signature (`keystore.properties`,
`*.jks`) sont exclues par `.gitignore`.

**Chaîne YouTube** (présentation et tutoriels) : https://www.youtube.com/@Xtremtrott
(`AppLinks.YOUTUBE_URL`, lien « Tutoriels vidéo » dans *À propos* ; bouton « ▶ Voir le tuto vidéo » sur
l'écran d'installation de l'app montre via `AppLinks.WEAR_TUTORIAL_URL`, à remplacer par l'adresse de
la vidéo dédiée quand elle existera).

Bibliothèques tierces de l'installation sans fil de l'app montre :
[libadb-android](https://github.com/MuntashirAkon/libadb-android) (GPL-3.0-or-later ou Apache-2.0),
[Conscrypt](https://github.com/google/conscrypt) (Apache-2.0, TLS 1.3) et
[Bouncy Castle](https://www.bouncycastle.org/) (licence MIT, certificat de l'appareil).
