# Politique de confidentialité — Xtremwheel EUC

*Dernière mise à jour : 7 décembre 2026*

Xtremwheel EUC est une application libre (GPL v3) de télémétrie et de réglage pour gyroroues,
basée sur WheelLog.Android. Elle fonctionne **sans compte et sans serveur Xtremwheel** : aucune
donnée n'est envoyée à l'éditeur de l'application.

## Données traitées sur votre appareil

- **Données de la roue** (vitesse, batterie, tension, températures, réglages) reçues en Bluetooth.
- **Position GPS** (si vous l'autorisez) : traces des sorties, carte, météo, écran Trace de la montre.
- **Journaux de sortie** (CSV / GPX) enregistrés dans le stockage de votre téléphone.
- **Commandes vocales** (si vous les activez) : la reconnaissance vocale est assurée par le service
  de reconnaissance d'Android (Google ou celui du fabricant) ; l'analyse des commandes et des
  questions se fait ensuite sur le téléphone.
- **Montre Wear OS** : les données sont échangées directement entre le téléphone et la montre.

Ces données restent sur vos appareils. Vous pouvez les supprimer en effaçant les données de
l'application ou les fichiers de journaux.

## Services externes contactés

| Service | Quand | Ce qui est envoyé |
|---|---|---|
| Open-Meteo (`api.open-meteo.com`) | Option « Météo » activée | Position approximative (coordonnées) |
| Serveurs de tuiles OpenStreetMap | Affichage de la carte | Zone de carte demandée (pas d'identifiant) |
| electro.club | Uniquement si vous activez l'envoi des sorties et vous connectez | Les sorties que vous choisissez d'envoyer, avec votre compte electro.club |
| Service de reconnaissance vocale d'Android | Commandes vocales activées | L'audio de la commande, selon la politique de ce service |

Chaque service applique sa propre politique de confidentialité.

## Permissions

Bluetooth (connexion à la roue), localisation (GPS, recherche Bluetooth sur les anciens Android),
micro (commandes vocales), notifications, stockage (journaux). Chaque permission ne sert qu'à la
fonction correspondante et peut être retirée dans les réglages d'Android.

## Aucune garantie

L'application est fournie « telle quelle », sans aucune garantie (voir [LICENSE](LICENSE)). Elle ne
remplace ni votre vigilance ni les alertes de votre roue.

## Contact

Pour toute question : ouvrez un ticket dans la section *Issues* du dépôt GitHub du projet.
