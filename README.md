# VisionPartage
# VisionPartage

Application Android de partage d'écran consensuel avec diffusion WebRTC.

## Fonctionnement

1. Déployez le serveur de signalisation contenu dans `server/`.
2. Ouvrez l'interface Web depuis le navigateur et créez une salle.
3. Lancez l'application Android.
4. Collez l'adresse du serveur et le code de la salle.
5. Pour autoriser le pilotage (Android 7+), activez manuellement le service d'accessibilité VisionPartage dans les réglages Android et cochez l'autorisation dans l'app.
6. Autorisez la capture d'écran, puis communiquez le code de salle au spectateur.

Le serveur ne reçoit que les messages de négociation WebRTC. Le média circule directement entre les appareils via WebRTC.
Le pilotage à distance est désactivé par défaut. Quand l'utilisateur l'autorise, le spectateur peut toucher, balayer et saisir du texte dans les champs non protégés. Les champs de mot de passe, les paramètres Android et les écrans système courants de permission sont exclus. Arrêter le partage ferme aussi le canal de pilotage. Ne communiquez le code de salle qu'à la personne autorisée : toute personne qui le possède peut rejoindre la session.

## Serveur

### Déployer sur Render

1. Connectez-vous à Render et choisissez **New → Blueprint**.
2. Reliez le dépôt GitHub `leopoldinenganbouo-prog/VisionPartage` et sélectionnez la branche `main`.
3. Vérifiez le service `visionpartage` défini dans `render.yaml`, puis choisissez **Apply**.
4. Attendez la fin du déploiement. Render fournit une adresse `https://...onrender.com`.
5. Dans l'application Android et la page spectateur, utilisez l'adresse WebSocket `wss://...onrender.com/ws`.

La page spectateur est disponible à l'adresse HTTPS du service, sans `/ws`. Le plan gratuit peut mettre le service en veille lorsqu'il est inactif; la première connexion après une veille peut prendre un moment.

Le serveur de signalisation est accessible publiquement sur Internet. Il relaie les négociations et protège les sessions uniquement par leur code de salle; ne partagez ce code qu'avec les personnes autorisées.

```bash
cd server
npm install
npm start
```

Par défaut, le serveur écoute sur le port `8080`. Pour un usage Internet, configurez HTTPS/WSS derrière un reverse proxy (Nginx, Caddy ou un hébergeur compatible WebSocket).

## Android

Dans `MainActivity`, configurez `DEFAULT_SIGNALING_URL` dans `app/build.gradle.kts` avec l'adresse publique `wss://.../ws`, ou renseignez-la dans l'application.

Puis :

```bash
gradle assembleDebug
```