# Gowal

Application Android de partage d’écran et d’assistance à distance consensuelle avec diffusion WebRTC.

## Fonctionnement

1. Créez un profil Gowal (nom et photo, conservés localement).
2. Déployez le serveur de signalisation contenu dans `server/` pour le mode Internet.
3. Configurez la salle ou démarrez un partage Wi-Fi local avec le QR affiché.
4. L’hôte autorise explicitement la capture d’écran et, s’il le souhaite, le pilotage.

Le serveur relaie la signalisation et le profil de l’hôte pendant la connexion; le média circule directement entre les appareils via WebRTC.
Le pilotage à distance est désactivé par défaut. Quand l’utilisateur l’autorise, le contrôleur doit aussi fournir le code demandé dans l’app. Ce code fixe est partagé par toutes les installations et ne constitue pas un secret fort; il ne remplace ni le consentement de l’hôte, ni la permission Android d’accessibilité. Les champs de mot de passe et les écrans système sensibles restent exclus. L’hôte peut arrêter le partage depuis l’app ou la notification.

L'application inclut aussi un mode Wi-Fi local hors ligne entre deux téléphones Android; ce mode n'utilise pas Render. Le mode **Partager via Render** reste disponible pour les connexions par Internet.

## Partage Wi-Fi local hors ligne

Le mode local utilise un point d'accès Wi-Fi temporaire créé par Android et ne contacte pas Render ni Internet.

1. Sur le téléphone qui partage, appuyez sur **Partager en Wi-Fi local**.
2. Autorisez les appareils à proximité (Android 13+) ou la permission de localisation demandée par Android (versions plus anciennes).
3. Scannez le QR Wi-Fi avec l’appareil photo du téléphone contrôleur, ou rejoignez manuellement le réseau; gardez le code de salle à portée.
4. Sur le deuxième téléphone Android, ouvrez **Recevoir / piloter** et rejoignez la salle; pour piloter, demandez l’accès puis saisissez le code.

Chaque profil est conservé sur son téléphone. En Wi-Fi local, les profils Android sont échangés pendant la connexion; le spectateur Web reçoit le profil de l’hôte. L’hôte doit garder Gowal ouvert durant le partage. **Arrêter le partage** ferme le flux et le point d’accès temporaire. Le mode Internet reste disponible avec **Partager via Render**.

Le mode Wi-Fi local nécessite Android 8 (API 26) ou ultérieur. Il ne fonctionne pas sur les versions Android plus anciennes.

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

### Préparer une publication Google Play

L'APK `debug` distribué par les Actions GitHub est destiné aux essais; sa signature de débogage ne constitue pas une identité de publication durable et Play Protect peut le bloquer. Ne désactivez pas Play Protect pour l'installer.

Pour créer un bundle de production signé :

1. Créez une clé d'envoi privée avec `keytool` et sauvegardez-la en lieu sûr. Ne la commitez pas et ne l'envoyez pas dans une conversation.
2. Ajoutez les propriétés `VP_UPLOAD_STORE_FILE`, `VP_UPLOAD_STORE_PASSWORD`, `VP_UPLOAD_KEY_ALIAS` et `VP_UPLOAD_KEY_PASSWORD` à `~/.gradle/gradle.properties` sur votre machine.
3. Lancez `./gradlew bundleRelease`. Le fichier à envoyer dans la Play Console sera `app/build/outputs/bundle/release/app-release.aab`.
4. Configurez Play App Signing, une fiche de confidentialité, les déclarations de collecte/partage, et la déclaration ainsi que la vidéo de démonstration de l'API Accessibility demandées par Play Console.
5. Soumettez d'abord une version à un test fermé et répondez à tout retour de Play Protect ou de l'examen Play.

La clé d'envoi est nécessaire pour les mises à jour signées : conservez une sauvegarde sécurisée. Ce projet ne peut ni effacer un verdict Play Protect, ni garantir l'acceptation de l'usage de l'accessibilité; Google décide après examen. Voir aussi [`PRIVACY.md`](PRIVACY.md), à compléter et publier sur une URL publique avant soumission.

Exemple de création (choisissez vos propres mots de passe et ne les partagez pas) :

```bash
keytool -genkeypair -v -keystore "$HOME/visionpartage-upload.jks" \
  -alias visionpartage-upload -keyalg RSA -keysize 2048 -validity 10000
```

Ajoutez ensuite à `~/.gradle/gradle.properties` (remplacez les valeurs localement) :

```properties
VP_UPLOAD_STORE_FILE=/chemin/absolu/vers/visionpartage-upload.jks
VP_UPLOAD_STORE_PASSWORD=VOTRE_MOT_DE_PASSE
VP_UPLOAD_KEY_ALIAS=visionpartage-upload
VP_UPLOAD_KEY_PASSWORD=VOTRE_MOT_DE_PASSE
```