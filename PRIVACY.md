# Gowal — notice de confidentialité (projet)

Cette notice décrit le fonctionnement du code de Gowal. Avant toute publication, le développeur doit la relire, la dater, la publier sur une URL publique et vérifier qu'elle correspond à l'hébergement réellement utilisé.

## Données traitées

- La capture de l'écran est encodée par l'appareil Android et transmise au pair via WebRTC. Le serveur de signalisation ne reçoit pas le flux vidéo.
- Le serveur de signalisation relaie temporairement le code de salle, le nom et la photo de profil, les descriptions de connexion WebRTC (SDP) et les candidats ICE nécessaires à l'établissement de la session. Ces données restent en mémoire dans l'application serveur; elles ne sont pas enregistrées par le code du projet.
- Render, le fournisseur d'hébergement choisi par l'opérateur du serveur, peut traiter des données techniques de connexion conformément à ses propres conditions.
- En mode Wi-Fi local, la signalisation et le flux restent sur le réseau Wi-Fi local; aucun serveur Render n'est utilisé.
- Le nom et la photo de profil sont conservés dans les préférences locales. Ils sont échangés entre les applications Android pendant la connexion; en mode spectateur Web, le profil de l'hôte est transmis au navigateur.
- Si le pilotage distant est activé, les gestes et le texte explicitement envoyés par le contrôleur sont transmis au téléphone hôte via le canal de données WebRTC. Android Accessibilité exécute les gestes ou insère le texte dans un champ éditable non protégé. Le code du projet ne transmet pas les contenus de l'écran à un compte VisionPartage.

Le projet n'intègre pas de compte utilisateur, d'outil analytique ou de publicité.

## Permissions et choix de l'utilisateur

La capture d'écran nécessite l'autorisation Android MediaProjection à chaque session. Le pilotage distant est facultatif; il nécessite l'activation manuelle du service d'accessibilité Android, une option explicite dans l'application et la validation du code de pilotage sur l'hôte. Ce code fixe est commun à toutes les installations et n'est pas un secret fort. L'utilisateur peut arrêter une session depuis l'app ou sa notification et désactiver l'accessibilité dans les paramètres Android.

Les codes de salle sont des secrets temporaires : toute personne qui les connaît peut tenter de rejoindre la salle. Ne les partagez qu'avec le destinataire prévu.

## Conservation et contact

Le code source du serveur ne conserve pas les messages de signalisation dans une base de données. Les journaux ou métadonnées conservés par l'hébergeur sont soumis à sa politique de confidentialité. Le responsable de la publication doit ajouter ici son moyen de contact avant une diffusion publique.

Cette notice de projet n'est pas un avis juridique ni une déclaration Play Console préremplie. Le développeur doit vérifier les règles actuelles de Google Play, notamment pour l'API Accessibility, avant de soumettre l'application.
