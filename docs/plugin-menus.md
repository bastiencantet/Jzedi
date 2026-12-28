# Menus des extensions IntelliJ

Depuis **Tools → Plugin Marketplace → Marketplace**, installer une archive officielle gratuite. Jzedi recharge les contributions en arrière-plan au lancement, après installation et après suppression. Les intégrations de services marquées « native » dans **Tested** sont indépendantes de ces archives.

Le lecteur suit les modules déclarés dans `content`, les groupes, les références, les séparateurs et les contributions `add-to-group`. Il utilise les textes XML et les clés de base des fichiers de messages. Les positions relatives sont résolues dans un même groupe du plugin. Les menus de l’hôte reçoivent les nouvelles entrées à la fin. Les emplacements inconnus ne sont pas ajoutés à la barre de menus.

| Archive examinée | Emplacement déclaré | Exemple |
| --- | --- | --- |
| Docker 262.13037.25 | Tools → Services → Docker | Docker Connection |
| Kubernetes 252.28539.170 | Tools → Services → Kubernetes | Add Clusters |
| String Manipulation 9.16.0 | Edit → String Manipulation | Switch Case |

Un libellé visible ne garantit pas que son action fonctionne. Une classe absente du catalogue d’actions de la passerelle reste désactivée. Les actions Java candidates exigent un accord, donné une fois par plugin installé. Les groupes construits dynamiquement en Java et les menus contextuels de l’éditeur ne sont pas rendus. Les sous-menus Docker et Kubernetes n’exécutent pas leurs services IntelliJ.

## Actions sur le document actif

Sélectionner du texte dans un éditeur simple. Ouvrir **Tools → Run IntelliJ Action…**, choisir le JAR de démonstration PotPourri puis **Inspect Editor** ou **Selection Summary**. Le premier exemple demande une sélection principale non vide. Le second permet de vérifier les curseurs multiples.

Après l’accord, donné à l’installation ou à la première exécution, Jzedi vérifie que le même fichier est toujours actif. Il transmet à la JVM son chemin local éventuel, le nom du projet, le texte non enregistré, les sélections et l’arbre syntaxique disponible. Un onglet sans chemin ne fournit aucun VirtualFile. Les positions sont en UTF-16. Une exécution peut appliquer une modification annulable au document actif, sauf si le fichier est en lecture seule. La JVM peut toujours accéder aux ressources autorisées au compte utilisateur.

Pour tester l’écriture, choisir **Wrap Selection** sur le texte `alpha`. Vérifier que le résultat est `[alpha]`, puis annuler avec ⌘Z et rétablir avec ⇧⌘Z. Les écritures de tous les curseurs forment une seule transaction. Une action autorisée qui déplace uniquement les curseurs met à jour la sélection sans écrire dans le document. Une exception, une réponse invalide ou un changement du fichier, de sa version, des sélections ou des autorisations empêche l’application du résultat. Le calcul des différences se fait en arrière-plan. La sauvegarde suit les réglages habituels de Jzedi.

### Options d’une action

Quand un plugin appelle `DialogWrapper.showAndGet()`, Jzedi peut afficher un résumé des paramètres actuels. **Use Shown Settings** confirme ces valeurs. **Cancel** abandonne les modifications du document, y compris les écritures effectuées avant le dialogue. Les valeurs ne sont pas encore modifiables dans cet aperçu. Un champ de mot de passe ou un contrôle inconnu interrompt l’action. Seules les écritures transmises à l’éditeur peuvent être abandonnées. Le processus Java reste en dehors d’une sandbox.

## Fenêtres interactives

Pour une archive locale, utiliser **Tools → Open IntelliJ Tool Window…** et choisir le JAR ou ZIP. Une archive installée qui déclare une fabrique peut également être ouverte depuis **View → Tool Windows** ou le bouton **Tool Window…** dans **Installed**. Le lancement nécessite Java 17 ou supérieur et un projet local de confiance. Lire le chemin de l’archive et le nom de la classe avant d’accepter. Pour un projet avec un seul dossier visible, la confirmation affiche également la racine qui sera fournie au plugin. Jzedi revérifie le dossier et la confiance du projet avant de lancer Java. La JVM exécute du code avec les permissions du compte. Aucun bac à sable ne protège les fichiers locaux.

Le panneau s’ouvre en bas. Les fenêtres suivantes rejoignent le même panneau. Les boutons de sélection conservent leur état. La croix ferme la fenêtre courante. Masquer le panneau ou changer de panneau dans ce dock termine toutes ses sessions.

Les plugins installés depuis le Marketplace partagent automatiquement une seule JVM, y compris entre projets. Aucun mode n’est à choisir. L’accord est donné une fois à l’installation, puis les fenêtres s’ouvrent directement. Un plugin installé avant ce changement demande l’accord à sa première ouverture. Chaque fenêtre reçoit un chargeur de classes distinct, mais ces plugins ne sont pas isolés les uns des autres. Une panne du processus ferme les fenêtres ouvertes. Le plugin dont la requête a échoué s’ouvre ensuite dans sa propre JVM jusqu’au redémarrage de Jzedi. La JVM commune s’arrête 60 secondes après la fermeture de la dernière fenêtre, ou immédiatement si elle a hébergé Services. Une archive choisie manuellement demande un accord à chaque ouverture et utilise toujours sa propre JVM.

Sur Mac, les fenêtres utilisent en priorité OpenJ9 25 dans `~/Library/Application Support/Jzedi/runtimes/openj9-25/Contents/Home`. Sans cette installation, elles utilisent le runtime de secours de PotPourri. Les actions ponctuelles restent sur le lanceur Java existant.

Sur Apple Silicon, **Install and Open** télécharge et vérifie les composants manquants puis reprend l’ouverture. Jzedi installe Temurin 25 dans le dossier utilisateur de Jzedi si aucun JDK adapté n’est disponible. Les fenêtres Services vérifient aussi les bibliothèques communes. Le guide de mise en route et les installateurs manuels se trouvent dans `Jzedi.app/Contents/Resources/potpourri/`.

Les tâches de progression en cours apparaissent dans le panneau. Le bouton d’annulation demande l’arrêt lorsque le plugin autorise l’opération.

Les onglets de contenu, les libellés, listes, séparateurs et boutons simples utilisent GPUI. Les boutons appellent les écouteurs Java sur le fil Swing et actualisent le contenu après le clic. Les composants Swing spécialisés dépendent des API prises en charge par le pont.

Pour un essai, utiliser le fichier `demo.jar` produit par la compilation de PotPourri dans `target/debug/build/potpourri-*/out/`. Ouvrir la fenêtre Counter, cliquer deux fois sur Increment et vérifier que le compteur vaut 2. Passer dans About puis revenir et cliquer sur Reset. Le compteur doit revenir à zéro et Reset doit être désactivé.

## Vue Services des plugins

Le bouton **Services** se trouve en bas de la barre d’outils à gauche. Le menu **View → Services** ouvre le même panneau. Il liste les plugins Services installés et activés, ou ouvre le **Plugin Marketplace** si la liste est vide. Sélectionner un fournisseur déjà accepté l’ouvre directement.

Sur Mac, lancer `script/install-potpourri-kotlin` pour les plugins qui utilisent Kotlin, Apache Commons Codec, Bouncy Castle, Guava, Gson, SnakeYAML, Commons Lang ou Jackson. Le script vérifie les empreintes des bibliothèques. Pour Docker 262.13037.25, utiliser Java 25. Relancer Jzedi après installation puis ouvrir **View → Tool Windows → Services · Docker**. Le dialogue précise les classes que l’archive demande à charger. Une JVM séparée conserve les droits du compte utilisateur.

Le panneau utilise les composants Islands et les couleurs du thème actif. Les chevrons ouvrent les branches. Un clic sur le libellé sélectionne le service et affiche son contenu à droite. Les flèches permettent de parcourir les lignes, de déplier une branche et de revenir au parent. Entrée ou un double-clic demande au plugin d’activer le service. Cette action peut contacter un serveur. Les icônes de l’arbre représentent le rôle des nœuds dans Jzedi. Sur une fenêtre étroite, les détails passent sous l’arbre.

La passerelle lit les fournisseurs et types de serveur dans les descripteurs du plugin. Les connexions restent propres à la session. Le bouton Refresh recharge l’arbre. Le panneau vérifie aussi en arrière-plan les événements de la session visible. Un événement Services actualise l’arbre en conservant les branches dépliées et, lorsque le service existe encore, la sélection. Pour vérifier le chemin complet sur le plugin de démonstration, ouvrir **Services · File Outline**, déplier le projet, puis sélectionner **local**. Le panneau affiche **Selected local**.

Le résolveur RPC appelle les backends déclarés par le plugin dans la JVM de sa fenêtre. Pour Docker, la création automatique est réservée par le plugin aux nouveaux utilisateurs d’IDEA Ultimate. Dans Jzedi, cliquer sur **+** puis déplier Docker et sélectionner son serveur. Le plugin peut contacter un serveur avec les droits du compte local. Le bouton **−** retire cette configuration en mémoire.

Le banc isolé OpenJ9 25 a validé Docker sur une socket Unix simulée. Il a lu les détails et les journaux du conteneur témoin, testé les filtres et vérifié la déconnexion, la fermeture du flux de journaux et la reconnexion après un refus. Le plugin a démarré, arrêté et supprimé un conteneur sur Docker Engine 27.5.1 dans une VM jetable. Le test de suppression a contrôlé l’annulation avant confirmation. Les réglages Docker du banc conservent les valeurs après annulation, puis appliquent le nom et l’adresse d’une socket simulée. La réouverture et la connexion affichent les valeurs appliquées et le conteneur témoin. La persistance après redémarrage et les autres types de connexion restent à vérifier. L’option `script/install-potpourri-kotlin --platform-clouds` installe les bibliothèques facultatives utilisées par Compose. Le banc affiche la hiérarchie projet, service et conteneur et lit les détails du conteneur. Le cycle de déploiement Compose reste à vérifier.

Dans le banc Kubernetes, deux contextes simultanés conservent leurs namespaces. Les détails, le manifeste YAML en lecture seule et les journaux du pod sont accessibles dans Services. Le pont du build 35 a reçu deux événements successifs dans la table Services sur un cluster K3s jetable. Les détails et les journaux d’un vrai pod ont aussi été lus avec un compte en lecture seule. Sur l’API simulée et le cluster K3s jetable, Cancel ne transmet aucune commande de suppression puis Delete retire le pod témoin et affiche le retour. Le compte de l’essai sur K3s peut supprimer uniquement ce pod. La création et la modification des ressources depuis le plugin restent ouvertes.

## Maintenance

Le pont source isole le contexte d’action et le défilement des onglets d’éditeur. Les actions du journal Kubernetes sont visibles dans le banc. Le suivi activé avec **Scroll to the End** reçoit les événements suivants dans le même onglet. Le second événement reste absent du journal déjà ouvert lors du rejeu strict, alors que la table Services reçoit les mises à jour. Le bouton Compose Stop a arrêté le seul conteneur témoin dans une VM jetable, avec une réponse HTTP 204 et un nettoyage confirmé. Le rejeu avec le pseudo-terminal du pont réussit aussi. Le banc redirige l’exécutable vers le client Compose ARM64 vérifié.

Le pont prend en charge les pseudo-terminaux macOS dans les fenêtres dédiées avec commandes. L’installation facultative `script/install-potpourri-kotlin --native-pty` vérifie les empreintes des trois JAR. Le chargement suit l’activation JNA existante `POTPOURRI_ENABLE_JNA=1`. La fixture ARM64 vérifie l’accès au terminal, ses dimensions, le répertoire courant, les arguments littéraux, le code de sortie et l’arrêt à la fermeture.

La branche embarque les sources de compilation de PotPourri à la révision `5f6894a72e4bc9cf14ce1f07cbe1d0c936c9d9d0` dans `vendor/potpourri`. La [feuille de route de Jzedi](../ROADMAP.md) suit la livraison. Le dépôt PotPourri détaille les essais et les limites observées dans `docs/roadmap-plugins.md`. Le lecteur de descripteurs est partagé avec la passerelle. À l’ouverture d’une fenêtre, le plan peut activer des contributions facultatives si leurs fournisseurs sont déjà copiés avec les dépendances obligatoires. Cette règle couvre aussi les fragments de configuration legacy déclarés à la racine, lorsque leurs propres dépendances sont disponibles. Un choix distinct à l’ouverture permet également d’inclure les fournisseurs uniquement facultatifs détectés parmi les archives actives. Les chemins des archives copiées apparaissent dans la confirmation de lancement avant l’exécution. Le sélecteur d’actions autonomes utilise le même plan pour les archives couvertes par l’inventaire et confirme les archives supplémentaires avant d’exécuter Java. Pour vérifier une archive sans exécuter son code, lancer `cargo run --locked --example inspect_menus -- plugin.zip` dans PotPourri.

Le script macOS inclut la licence de la copie intégrée sous `Contents/Resources/LICENSE-POTPOURRI` et compare son contenu après extraction. Le test de paquet vérifie également le refus lorsque cette licence manque.

### Bibliothèques natives facultatives sur Mac

Le catalogue standard inclut Commons IO. JNA reste désactivée par défaut. Pour un essai avec des plugins de confiance, installer le catalogue standard puis lancer `script/install-potpourri-kotlin --jna-only`. Démarrer ensuite le binaire avec `POTPOURRI_ENABLE_JNA=1` dans son environnement. Ce choix concerne tous les plugins du processus et leur permet d’utiliser les bibliothèques natives du système. Quitter entièrement Jzedi et le relancer sans cette variable pour désactiver ce complément du catalogue.

Les preuves Docker et Kubernetes utilisent le banc isolé. La JVM du poste de travail conserve les droits du compte utilisateur.

Avant d’ouvrir une fenêtre Java, Jzedi indique les dépendances obligatoires du descripteur qui ne correspondent à aucune archive installée. Les types fournis directement par le pont peuvent satisfaire certaines de ces déclarations.

Une fenêtre de Services peut afficher les dialogues Swing qui demandent une sélection et une confirmation. La fermeture annule le dialogue. Les champs de texte simples transmettent leur valeur au plugin avec « Set ». Le formulaire conserve sa propre confirmation ou annulation. Les champs masqués restent indisponibles.

Une archive Marketplace devient visible après publication de son reçu puis de son contenu. Une installation interrompue entre les deux étapes peut être relancée. L’installation et le retrait dans deux processus sont verrouillés par identifiant de plugin. Les chemins et le format du reçu restent lisibles par les versions précédentes.

Dans **Installed**, **Disable** retire les entrées des menus et ferme les fenêtres qui utilisent l’archive Java, y compris via une dépendance. **Enable** rétablit ces entrées et les prochaines ouvertures repassent par le dialogue de confiance de Jzedi.

Le bouton **Update…** d’un résultat Marketplace déjà installé vérifie la dernière version publique d’une archive Java gratuite. Jzedi ferme les fenêtres utilisant la version précédente après le remplacement. L’accord donné à l’installation reste valable pour la nouvelle version.

Le tableau de bord Docker utilise les groupes facultatifs de `script/install-potpourri-kotlin --jackson-kotlin` et `script/install-potpourri-kotlin --miglayout-only`. Le banc observe une valeur provenant de l’inspection dans Dashboard et une ligne de la réponse dans Log, puis vérifie la déconnexion et la réouverture.

La palette de commandes propose **Attach Editor to Plugin Window** quand un projet local approuvé est ouvert. Ouvrir un fichier dans la racine autorisée du projet, laisser la fenêtre du plugin ouverte et confirmer la copie. Le dialogue indique le chemin, le plugin et le partage des modifications non enregistrées. La copie accueille les actions d’éditeur déclarées par le plugin. Elle est en lecture seule et se ferme par **Close attached editor**. Les onglets distincts, dont les comparaisons, restent accessibles dans Services. La fenêtre accepte jusqu’à 64 Kio de texte et 128 Kio pour l’instantané sérialisé avec ses nœuds PSI.

Le catalogue inclut une famille optionnelle Ktor CIO 3.2.3 pour les plugins qui utilisent cette API. `vendor/potpourri/script/install-kotlin-mac --ktor-only` installe le groupe épinglé après vérification des empreintes. L’installation standard conserve sa sélection actuelle.

Le groupe facultatif `script/install-potpourri-kotlin --platform-coroutines` fournit les cinq bibliothèques épinglées utilisées par le formulaire Docker. Les bibliothèques restent dans le répertoire du runtime et leur empreinte est vérifiée avant le chargement.

Dans le banc isolé, Dart Analysis ouvre sa fenêtre. Les commandes de regroupement par sévérité et de navigation automatique changent puis rétablissent chacune leur état. Le profil de test est sans SDK. L’analyse d’un projet Dart reste à valider.

Jzedi transmet son nom et sa version aux workers de plugins avec la révision de compatibilité `252.28539.166`. Le stockage d’identifiants des plugins est en mémoire, distinct pour chaque fenêtre, et effacé à sa fermeture. Le rendu SVG local utilise le moteur JSVG vérifié s’il est installé.

Le runtime SQLite JDBC facultatif s’installe avec `vendor/potpourri/script/install-kotlin-mac --sqlite-jdbc`. Le catalogue vérifie les deux JAR classifiés pour macOS et les charge dans le worker du plugin.

Les modules Java reçoivent un dossier personnel et un dossier temporaire privés dans le répertoire jetable de leur worker. Pour les plugins qui utilisent un chemin de configuration par défaut, le sélecteur permet de fournir une copie de la configuration du projet. Les actions ChatGPT suivent leur propre réglage d’accès au trousseau.
