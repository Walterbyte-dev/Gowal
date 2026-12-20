# VisionPartage
# VisionPartage

Application Android de partage d'écran consensuel avec diffusion WebRTC.

## Fonctionnement

1. Déployez le serveur de signalisation contenu dans `server/`.
2. Ouvrez l'interface Web depuis le navigateur et créez une salle.
3. Lancez l'application Android.
4. Collez l'adresse du serveur et le code de la salle.
5. Autorisez la capture d'écran, puis partagez le lien affiché.

Le serveur ne reçoit que les messages de négociation WebRTC. Le média circule directement entre les appareils via WebRTC.

## Serveur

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