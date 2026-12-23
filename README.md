# Gowal
# Gowal

Application Android **Gowal** de partage d'écran consensuel avec diffusion WebRTC.

## Fonctionnement

1. Déployez le serveur de signalisation contenu dans `server/`.
2. Ouvrez l'interface Web depuis le navigateur et créez une salle.
3. Lancez l'application Android.
4. Collez l'adresse du serveur et le code de la salle.
5. Pour autoriser le pilotage (Android 7+), activez manuellement le service d'accessibilité Gowal dans les réglages Android et cochez l'autorisation dans l'app.
6. Autorisez la capture d'écran, puis communiquez le code de salle au spectateur.

Le serveur ne reçoit que les messages de négociation WebRTC. Le média circule directement entre les appareils via WebRTC.
Le pilotage à distance est désactivé par défaut. Quand l'utilisateur l'autorise, le spectateur peut toucher, balayer et saisir du texte dans les champs non protégés. Les champs de mot de passe, les paramètres Android et les écrans système courants de permission sont exclus. Arrêter le partage ferme aussi le canal de pilotage. Pour Render, l'accès nécessite une vérification serveur et le code de salle; en Wi-Fi local, protégez le code de salle et le mot de passe du réseau.

L'application inclut aussi un mode Wi-Fi local hors ligne entre deux téléphones Android; ce mode n'utilise pas Render. Le mode **Partager via Render** reste disponible pour les connexions par Internet.

## Partage Wi-Fi local hors ligne

Le mode local utilise un point d'accès Wi-Fi temporaire créé par Android et ne contacte pas Render ni Internet.

1. Sur le téléphone qui partage, appuyez sur **Partager sans Internet (Wi-Fi local)**.
2. Autorisez les appareils à proximité (Android 13+) ou la permission de localisation demandée par Android (versions plus anciennes).
3. Rejoignez le réseau Gowal affiché dans la boîte de dialogue et notez son mot de passe et le code de salle.
4. Sur le deuxième téléphone Android, installez la même app, rejoignez le réseau via les réglages Wi-Fi, puis appuyez sur **Recevoir depuis un autre téléphone**.
5. Vérifiez l'adresse IP de l'hôte (l'adresse de passerelle du Wi-Fi est préremplie), saisissez le code de salle, puis connectez-vous. En mode local, le code de salle aléatoire et le mot de passe du réseau Wi-Fi autorisent le contrôleur; le code Render n'est pas utilisé.

L'hôte doit garder Gowal ouvert durant le partage. Pour arrêter, il appuie sur **Arrêter le partage** et envoie une demande au contrôleur. Le contrôleur peut accepter ou refuser; l'acceptation ferme sa connexion. Le point d'accès temporaire est fermé lorsque la session prend fin.

Le mode Wi-Fi local nécessite Android 8 (API 26) ou ultérieur. Il ne fonctionne pas sur les versions Android plus anciennes.

## Serveur

### Déployer sur Render

1. Connectez-vous à Render et choisissez **New → Blueprint**.
2. Reliez le dépôt GitHub `Walterbyte-dev/Gowal` et sélectionnez la branche `main`.
3. Vérifiez le service `gowal` défini dans `render.yaml`, puis choisissez **Apply**. Render demandera la valeur de `CONTROLLER_PASSWORD`; saisissez-la dans le formulaire Render, jamais dans le dépôt ou le code Android.
4. Attendez la fin du déploiement. Render fournit une adresse `https://...onrender.com`.
5. Dans l'application Android et la page spectateur, utilisez l'adresse WebSocket `wss://...onrender.com/ws`.

La page spectateur est disponible à l'adresse HTTPS du service, sans `/ws`. Le plan gratuit peut mettre le service en veille lorsqu'il est inactif; la première connexion après une veille peut prendre un moment.

Dans Gowal, renseignez l'adresse WSS Render, le code de salle et votre profil, puis entrez le mot de passe contrôleur dans **Code d’accès Render**. Le bouton **Vérifier et ouvrir Render** envoie le code par HTTPS au serveur. Si Render l'accepte, il retourne un ticket aléatoire à usage unique et à courte durée de vie; seul ce ticket rejoint ensuite la salle WebSocket. Le mot de passe n'est ni inclus dans l'APK ni conservé par l'application.

La page Web autonome utilise la même vérification. Render refuse l'accès si `CONTROLLER_PASSWORD` n'est pas configuré. Le serveur limite les tentatives incorrectes. Le code de salle reste nécessaire pour identifier la session.

```bash
cd server
npm install
npm start
```

Avant `npm start`, définissez `CONTROLLER_PASSWORD` dans l'environnement local ou le gestionnaire de secrets de votre hébergeur; ne l'ajoutez jamais à un fichier suivi par Git. Sans cette variable, l'authentification est refusée. Par défaut, le serveur écoute sur le port `8080`. Pour un usage Internet, configurez HTTPS/WSS derrière un reverse proxy (Nginx, Caddy ou un hébergeur compatible WebSocket).

## Android

Dans `MainActivity`, configurez `DEFAULT_SIGNALING_URL` dans `app/build.gradle.kts` avec l'adresse publique `wss://.../ws`, ou renseignez-la dans l'application.

Puis :

```bash
gradle assembleDebug
```

### Préparer une publication Google Play

L'APK `debug` distribué par les Actions GitHub est destiné aux essais; sa signature de débogage ne constitue pas une identité de publication durable et Play Protect peut le bloquer. Ne désactivez pas Play Protect pour l'installer.

Pour créer un bundle de production signé :

1. Créez une clé d'envoi privée avec `keytool` et sauvegardez-la en lieu sûr. Ne la commitez pas et ne l'envoyez pas dans une conversation.
2. Ajoutez les propriétés `GOWAL_UPLOAD_STORE_FILE`, `GOWAL_UPLOAD_STORE_PASSWORD`, `GOWAL_UPLOAD_KEY_ALIAS` et `GOWAL_UPLOAD_KEY_PASSWORD` à `~/.gradle/gradle.properties` sur votre machine.
3. Lancez `./gradlew bundleRelease`. Le fichier à envoyer dans la Play Console sera `app/build/outputs/bundle/release/app-release.aab`.
4. Configurez Play App Signing, une fiche de confidentialité, les déclarations de collecte/partage, et la déclaration ainsi que la vidéo de démonstration de l'API Accessibility demandées par Play Console.
5. Soumettez d'abord une version à un test fermé et répondez à tout retour de Play Protect ou de l'examen Play.

La clé d'envoi est nécessaire pour les mises à jour signées : conservez une sauvegarde sécurisée. Ce projet ne peut ni effacer un verdict Play Protect, ni garantir l'acceptation de l'usage de l'accessibilité; Google décide après examen. Voir aussi [`PRIVACY.md`](PRIVACY.md), à compléter et publier sur une URL publique avant soumission.

Exemple de création (choisissez vos propres mots de passe et ne les partagez pas) :

```bash
keytool -genkeypair -v -keystore "$HOME/gowal-upload.jks" \
  -alias gowal-upload -keyalg RSA -keysize 2048 -validity 10000
```

Ajoutez ensuite à `~/.gradle/gradle.properties` (remplacez les valeurs localement) :

```properties
GOWAL_UPLOAD_STORE_FILE=/chemin/absolu/vers/gowal-upload.jks
GOWAL_UPLOAD_STORE_PASSWORD=VOTRE_MOT_DE_PASSE
GOWAL_UPLOAD_KEY_ALIAS=gowal-upload
GOWAL_UPLOAD_KEY_PASSWORD=VOTRE_MOT_DE_PASSE
```