# Feuille de route Jzedi

Jzedi est un IDE natif basé sur Zed. La première cible est de remplacer WebStorm sur un projet TypeScript au quotidien. La seconde apporte les workflows Java d’IntelliJ Community. Les palettes Islands claire et sombre et les icônes de fenêtres d’outils proviennent d’IntelliJ Community. Les raccourcis JetBrains et les fenêtres d’outils familières facilitent la migration.

## Reprise après la publication 0.1.25

La [0.1.25 publique](https://github.com/bastiencantet/Jzedi/releases/tag/v0.1.25) est le build 58 macOS ARM64. Elle livre le bouton Services et l’installation guidée de Java 25 et des bibliothèques nécessaires. La branche locale `feature/islands-notifications` ajoute la cloche, le journal de session et le lien vers les notes de la version installée. Le toast a été observé sur Mac. Les tests GPUI couvrent l’ouverture et la fermeture du panneau et la conservation du lien après fermeture du toast.

| Priorité | Travail restant | Critère de sortie |
| --- | --- | --- |
| 1 | Livrer les notifications | Sur le ZIP candidat, passer du build 58 au nouveau build, ouvrir le changelog depuis le toast puis depuis le journal, relancer et vérifier que l’avis apparaît une seule fois. Publier le ZIP et son empreinte. |
| 2 | Valider Docker et Kubernetes depuis l’IDE distribué | Rejouer les archives officielles sur Docker Engine et K3s jetables. Vérifier les journaux en direct, la reconnexion, les erreurs, l’annulation et les réglages après redémarrage. Comparer les résultats visibles dans Services avec l’état du moteur ou du cluster. |
| 3 | Étendre les parcours du catalogue | Sur CheckStyle, résoudre le diagnostic de ChangeListManager et vérifier le scan d’un fichier modifié. Pour les 100 versions épinglées, publier les résultats par fonctionnalité et mesurer la mémoire de Jzedi et de la JVM après activation puis désactivation. |
| 4 | Valider une journée de travail WebStorm | Sur le même monorepo React/Node, déplacer un export entre paquets, annuler, déboguer et relancer un test en échec, puis faire un commit partiel depuis un worktree rouvert. Comparer Changes, le diff et la navigation en clair et sombre. |
| 5 | Préparer la stable macOS | Vérifier les extensions Zed après synchronisation du socle, le retour arrière avec conservation des réglages, l’accessibilité et la notarisation. Le jalon Java garde ses essais Maven, Gradle et JUnit distincts. |

Les preuves historiques des builds précédents sont conservées ci-dessous. Le [suivi détaillé de PotPourri](https://github.com/bastiencantet/PotPourri) complète cette feuille de route.

## Moteur indépendant

[PotPourri](https://github.com/bastiencantet/PotPourri) gère les archives, les thèmes et la passerelle Java. Jzedi conserve les commandes de l’éditeur, les contrôles de confiance et le rendu GPUI. Cette branche compile la copie intégrée dans `vendor/potpourri`. Aucun clone voisin n’est requis.

## De la version locale 0.1.19 à la livraison

Le code de la branche embarque PotPourri `5f6894a`. Il ajoute le PSI structuré pour le document YAML et les contrôles Swing génériques nécessaires aux onglets, dialogues et listes de Services. Le banc isolé valide les données d’environnement et de journal Docker, la déconnexion et la réouverture, ainsi que la connexion au contexte Kubernetes simulé, la sélection de son namespace et les détails du pod témoin et la lecture puis la fermeture des onglets de journaux et du manifeste YAML en lecture seule dans Services. Dans les réglages Docker, le banc annule puis applique le nom et l’adresse d’une connexion de session, rouvre le formulaire et se connecte à la socket Unix simulée. Dans Kubernetes, le banc simulé puis le cluster K3s jetable confirment l’absence d’appel de suppression après annulation, puis l’appel unique après confirmation, le retrait du pod et la notification. Le même banc a vérifié la lecture et la fermeture du journal des événements du namespace, l’application et l’annulation du mode d’affichage dans les réglages Kubernetes et la reconnexion Docker après un refus du moteur simulé. Le plugin Kubernetes a aussi lu les détails et les journaux d’un vrai pod dans le cluster K3s jetable, avec un compte en lecture seule. Sur Docker Engine 27.5.1 dans une VM jetable, Services lit les détails et les journaux du conteneur témoin et se déconnecte. Le plan de contributions active les modules facultatifs dont les exigences sont internes au plugin. Jzedi peut proposer les fournisseurs installés uniquement facultatifs avant l’ouverture de la fenêtre. La JVM exécute le fragment témoin après cette sélection dans le banc du pont. Le même choix est disponible pour les actions autonomes et la fixture lit une ressource du fournisseur copié. La table Services Kubernetes reçoit un second événement en direct sur le cluster jetable. La JVM expose les actions des seuls modules facultatifs actifs. Le banc vérifie le démarrage et l’arrêt Docker. La confirmation de suppression ne transmet aucune requête après Non et supprime le conteneur jetable après Oui. Le filtre Docker masque et restaure le conteneur arrêté. La réouverture du journal Kubernetes affiche un événement récent du cluster jetable. Dans le banc isolé, Key Promoter X ouvre sa fenêtre et le bouton de mise en veille des notifications passe de désactivé à activé puis de nouveau à désactivé. PlantUML ouvre son écran d’accueil et la bascule de bordure autour des liens fonctionne. Translation affiche le carnet et ses actions, avec un blocage d’initialisation sur `ApplicationInfo`. CheckStyle ouvre l’onglet Scan. Le banc désactive puis réactive le filtre des avertissements. Le scan de fichier et les actions VCS restent à vérifier. Le banc Dart Analysis affiche la table et vérifie les bascules de regroupement par sévérité et de navigation automatique. L’analyse d’un projet avec SDK reste à valider. Le rejeu statique a vérifié les empreintes des 100 archives épinglées. Les opérations sur les ressources et la validation graphique restent ouvertes. Les essais de la passerelle portent sur le code local. Une version portant le même numéro sur GitHub peut contenir un pont différent. Conserver les révisions des deux dépôts avec chaque rapport.

Le bouton Services est enregistré avec l’espace de travail et reste disponible avant l’ouverture d’un plugin. Le panneau liste les fournisseurs activés à partir de leurs descripteurs. Une sélection utilise le lancement avec confirmation existant. L’entrée **View → Services** et la commande **Toggle Services** ouvrent le même panneau.

Le build local 56 (`1741acbbb8`) passe les contrôles du ZIP ARM64, du lanceur et de la signature ad hoc après extraction. Sur un profil macOS jetable hors ligne, le clic sur l’icône en bas à gauche affiche le panneau. Le bouton Marketplace ouvre le catalogue quand aucun fournisseur n’est activé. Avec deux descripteurs témoins, le panneau affiche uniquement le fournisseur activé. La présence de l’entrée de menu **View → Services** est vérifiée.

Le pont PotPourri `cb4ea01` distingue les erreurs de démarrage Java à l’ouverture d’une Tool Window. Le lanceur macOS exécuté avec les JDK masqués par le bac à sable affiche le diagnostic « Java was not found » dans le test de la fenêtre de démonstration. Avec Java disponible, les scénarios dédié et partagé passent. Le paquet inclut le guide de mise en route et l’installateur des bibliothèques vérifiées pour les plugins.

Le build local 57 (`2b50361ae2`) passe après extraction les contrôles du binaire ARM64, du lanceur, de la signature ad hoc et des fichiers d’installation embarqués. L’empreinte SHA-256 du ZIP livré est vérifiée.

Sur Apple Silicon, l’ouverture d’une Tool Window détecte les prérequis et propose **Install and Open** uniquement si un composant manque. Temurin 25 et les bibliothèques communes de Services sont installés avec vérification des empreintes dans le dossier utilisateur de Jzedi. La fenêtre reprend après installation et une nouvelle vérification de la confiance du projet. Les téléchargements et le réemploi des fichiers ont été testés sur un profil jetable. Les fenêtres Java de démonstration passent avec ce JDK en mode dédié et partagé.

Le parcours graphique du build 58 (`99d069df45`, PotPourri `1dc74aa`) démarre avec un dossier utilisateur vierge et les JDK système masqués. **Install and Open** installe Temurin 25 et les 17 bibliothèques communes. La vue Services de File Outline s’ouvre automatiquement et affiche le service **local** après dépliage du projet témoin.

Le ZIP du build 58 passe les contrôles d’extraction, d’architecture ARM64, du lanceur, des deux installateurs et de la signature ad hoc. L’empreinte SHA-256 est vérifiée sur l’artefact livré.

### Ordre de validation

| Étape | Travail restant dans Jzedi | Preuve de sortie |
|---|---|---|
| A · Poste de travail | Reprendre les surfaces M0, le design Islands, les icônes et polices, le double Shift, les réglages, Changes, le diff côte à côte et les worktrees | Comparer les écrans en clair et sombre sur Mac, petite et grande fenêtre. Ouvrir un worktree depuis le Finder et depuis les projets récents, vérifier chemin, branche et diff après redémarrage. |
| B · Journée WebStorm | Regrouper M1 à M3 dans un même projet React et Node. Terminer refactorings entre paquets, configurations Run/Debug, navigation vers les erreurs, tests, Git, HTTP, base et environnement distant | Sur une copie neuve, installer, modifier un composant, déplacer un export, corriger les imports, déboguer un test, résoudre un conflit et préparer un commit partiel. Reprendre le lendemain sans perdre la configuration. |
| C · Extensions et Services | M5 et lots 6 à 12 de PotPourri. Afficher les prérequis, conflits et permissions avant installation. Raccorder les erreurs asynchrones à GPUI, le formulaire Settings, la sélection et les événements de Services | Depuis les archives officielles, connecter un moteur Docker jetable et un cluster de test. Vérifier listes, détails, journaux, actions, annulation et déconnexion. Refaire le test après mise à jour et suppression. |
| D · Java et couverture du catalogue | M4 et lots 13 à 15. Distinguer les fonctions fournies par JDT LS des inspections apportées par un plugin. Couvrir les extensions de langage, thèmes, outils, services et intégrations natives | Rejouer les projets Maven et Gradle puis comparer les résultats des plugins au build IDE de référence. Afficher par version les fonctions validées, partielles, bloquées et non testées. |
| E · Candidate macOS | M6 et lot 16. Geler les versions, profiler Jzedi et la JVM ensemble, vérifier l’accessibilité, les licences, la signature, la notarisation et la récupération après incident | Sur un profil neuf, installer le ZIP, migrer les réglages, charger une extension Zed et une extension IntelliJ, mettre à jour puis revenir à la version précédente. Préserver documents et préférences. |
| F · Stable et suivi | Lot 17. Publier notes, empreintes, matrice et limites. Maintenir les écarts avec Zed et PotPourri. Tester Linux et Windows séparément avant de les annoncer | Télécharger la publication sur une autre machine, valider l’auto-update et refaire les parcours A à E affectés après chaque mise à niveau. |

A et B avancent en parallèle avec C et D. La candidate attend leurs résultats et la liste explicite des limites. Le support universel des plugins reste un objectif distinct de la sortie macOS. Une fonctionnalité ne passe en « validée » qu’avec un résultat observable sur le paquet annoncé.

L’écran Installed enregistre la désactivation des archives Java du Marketplace. Les actions et les fenêtres cessent d’être proposées. Les fenêtres déjà ouvertes qui utilisent l’archive passent à la fermeture après l’opération en cours. Les tests de stockage couvrent la lecture des anciens reçus, la désactivation, la réactivation et la conservation des octets. La mise à jour d’une archive Java gratuite installe les nouveaux octets sous un nom distinct et active le nouveau reçu après vérification. Les tests de stockage couvrent la conservation de la version précédente après une publication interrompue, puis la reprise avec des octets complets. Le scénario graphique sur deux projets et la libération mesurée des chargeurs restent à vérifier.

Les fixtures du pont vérifient le cache PSI par projet et son invalidation sur modification du PSI ou d’un fichier local. Les bibliothèques et leurs racines sont propres au projet et invalident le cache après publication. Le rejeu Flutter avec Dart épinglé affiche quatre invites de configuration du SDK. Le banc à sept JVM indépendantes mesure 582,8 Mio d’empreinte physique cumulée médiane sur trois passages du build 39.

Le pont PotPourri `2623a1e` accepte la racine d’un projet local. Jzedi la soumet à la confirmation d’ouverture lorsque le projet présente un seul dossier visible. Une fixture JVM vérifie que deux projets de même nom conservent leurs racines. CheckStyle détecte, conserve puis retire les règles conventionnelles du projet jetable.

Le pont intégré à la branche après le build 37 suit PotPourri `54bd289`. Les fixtures Java vérifient les tâches modales et asynchrones, leurs rappels et l’annulation à la fermeture. Le banc épinglé affiche aussi l’écran vide de Flutter Inspector. Les trois passages du build 37 avec six workers indépendants mesurent 545,5 Mio d’empreinte physique cumulée médiane.

Le pont intégré après le build 40 affiche l’arbre Compose sur le moteur simulé après installation du groupe facultatif. Les fixtures vérifient les flux ANSI, la fermeture de l’exécuteur et les actions déléguées. Les trois tests natifs d’activation et de remplacement Marketplace ont passé dans `extensions_ui`.

La branche fournit la commande **Attach Editor to Plugin Window**. Elle transmet un instantané en lecture seule après confirmation du fichier et de la fenêtre. La fixture de la JVM vérifie le contexte entre deux projets et la comparaison de la copie en mémoire avec une seconde version. La compilation et le test de la fixture passent. Le plugin Kubernetes ouvre la comparaison avec le pod de l’API simulée après choix du contexte. Le test vérifie l’instantané, le YAML du pod et la conservation du fichier sur disque. Le JAR du paquet passe aussi le scénario K3s en lecture seule. Le laboratoire simulé vérifie deux applications de la ConfigMap depuis le plugin et confirme que le fichier sur disque conserve son contenu témoin. Dans K3s, le compte borné au patch de cette seule ConfigMap vérifie deux changements successifs de valeur sans changer son UID. Un autre compte jetable limité à la création du seul nom témoin vérifie aussi la création puis la modification sur K3s. Le cycle complet dans K3s jetable passe depuis le pont source. Les deux clics Apply créent et modifient la même ConfigMap. Dans Services, Cancel préserve l’objet et Delete l’enlève après confirmation, avec un retour 404 vérifié. La validation graphique reste à vérifier.

Le pont ouvre les deux onglets GraphQL dans le banc isolé. Dans le projet jetable, la commande de redécouverte atteint la mise à jour des notifications d’éditeur. La découverte d’un schéma local reste à vérifier. Les 80 tests Rust de PotPourri et la suite de fixtures Java passent avec cette révision.

Le moteur SVG accepte les ressources locales de taille bornée et vérifie leur rendu. Le carnet Translation initialise et rafraîchit sa base jetable dans le banc hors ligne avec le pilote vérifié. L’installateur SQLite facultatif fournit maintenant les deux JAR classifiés de la version 3.55.0.0. Le rejeu du carnet passe après leur installation dans un profil jetable. Les notifications d’éditeur sont reflétées dans les onglets du pont et le rejeu de redécouverte GraphQL conserve son état d’attente.

La sonde Rust vérifie le chargement du carnet Translation avec le runtime installé et le dossier personnel privé de son worker. Le pont transmet les extensions déclarées aux fenêtres ordinaires et expose les avis de l’éditeur, les événements de modification et la lecture JAR bornée. Les 82 tests Rust et la suite Java passent. La découverte de schémas GraphQL réclame encore le modèle d’espace de travail.

Les fenêtres de plugins vérifient que le projet local conserve le même dossier et reste approuvé avant de transmettre une commande. Leur surveillance ferme aussi le panneau si le dossier ou la confiance change. Le test natif sur deux projets factices retire la confiance au premier et vérifie que seul son panneau se ferme. Le rejeu graphique sur deux fenêtres de projet reste ouvert.

Le pont intégré après le build 51 fournit un parcours VFS local borné et exclut les entrées symboliques. La fixture vérifie le parcours, la limite de profondeur et l’isolation des valeurs entre branches. Le prototype CheckStyle qui ajoute une racine source et un PSI texte atteint la résolution du module. Le diagnostic sur un fichier témoin reste à vérifier. Les API validées après le build 52 couvrent les rappels de lecture avec exception, l’existence d’un fichier local et le registre des plugins chargés. Le prototype CheckStyle atteint la demande du répertoire d’installation du plugin. Les barres Swing rendent leur progression et détachent leurs écouteurs à la fermeture. La sonde CheckStyle reconstruite sur le JAR 53 affiche la violation volontaire `MethodName` et donne zéro diagnostic pour le témoin conforme. Les fichiers sont inchangés. Le modèle de projet et la disposition de l’archive de la sonde restent à intégrer. La fermeture du moteur signale encore `OpDestroyChecker`.

Le pont source isole le contexte d’action et le défilement des onglets d’éditeur. Les actions du journal Kubernetes sont visibles dans le banc. Le second événement reste absent du journal déjà ouvert lors du rejeu strict, alors que la table Services reçoit les mises à jour. Le bouton Compose Stop a arrêté le seul conteneur témoin dans une VM jetable, avec une réponse HTTP 204 et un nettoyage confirmé. Le rejeu avec le pseudo-terminal du pont réussit aussi. Le banc redirige l’exécutable vers le client Compose ARM64 vérifié.

Le pont prend en charge les pseudo-terminaux macOS dans les fenêtres dédiées avec commandes. L’installation facultative `script/install-potpourri-kotlin --native-pty` vérifie les empreintes des trois JAR. Le chargement suit l’activation JNA existante `POTPOURRI_ENABLE_JNA=1`. La fixture ARM64 vérifie l’accès au terminal, ses dimensions, le répertoire courant, les arguments littéraux, le code de sortie et l’arrêt à la fermeture.

Le paquet local Jzedi 0.1.19 build 55 embarque Jzedi `65b9d01c9e` et PotPourri `5f6894a`. L’architecture ARM64, la signature ad hoc, la licence et le lancement ont été contrôlés après extraction. Le JAR exact valide la suite Java, le pseudo-terminal facultatif, les détails et journaux Docker, la sélection Compose et la table d’événements Kubernetes dans le banc simulé. Après **Scroll to the End**, un troisième événement arrive dans le même journal sans autre action ni réouverture, dans deux rejeux synchronisés avec l’envoi du second. Le retour hors ligne 54 → 55 → 54 après SIGKILL préserve les réglages, le fichier témoin et deux bases SQLite. L’empreinte SHA-256 du ZIP est `43cffd6e0e0ca29711135b061e6e8d3d35574d6561f7a0da3eafe5ec58f7f6da`, celle du JAR est `ab52e5d723fc8f5cbe9e381dd574585473ad49619a31d460f08e278db55c3f2c`.

Le même JAR confirme le suivi du journal déjà ouvert sur K3s jetable après un clic sur **Scroll to the End**. La VM supprime le namespace et s’éteint. Le banc Compose a aussi confirmé Stop, Restart et Down depuis le plugin sur Docker Engine 27.5.1 avec le client ARM64 du banc. Restart garde le même ID et Down arrête puis retire le conteneur. Le rejeu statique sur les 100 archives épinglées compte 50 098 références sans classe correspondante, soit 91 de moins que le build 53. Trois démarrages hors ligne du build 55 sur des profils neufs mesurent entre 292,8 et 1 350,9 ms jusqu’à la création de la base globale et au journal de démarrage.

Le paquet local Jzedi 0.1.19 build 54 embarque Jzedi `42e1634bac` et PotPourri `ff6aa15`. L’architecture ARM64, la signature ad hoc, la licence et le lancement ont été contrôlés après extraction. Le JAR exact valide la suite Java de cette révision, les détails et journaux Docker, la sélection Compose, deux contextes Kubernetes, la table d’événements en direct et la comparaison YAML dans le banc simulé. Le retour hors ligne 53 → 54 → 53 après SIGKILL préserve les réglages, le fichier témoin et deux bases SQLite. L’empreinte SHA-256 du ZIP est `c908bb2932f5edb1b1a64b0b6838a35fd68e2c02281ef586eadf055388efb3c7`, celle du JAR est `2e3956ed87b06aa764273814c6804db04a46f57e88021df1e3fbf9550a140aff`.

Le paquet local Jzedi 0.1.19 build 53 embarque Jzedi `1bd6232d9b` et PotPourri `8907234`. L’architecture ARM64, la signature ad hoc, la licence du pont et le lanceur passent après extraction. Le JAR exact valide la suite Java, le rendu des barres de progression et leurs mises à jour, les détails et journaux Docker, les commandes Compose sur sélection, deux contextes Kubernetes, le second événement dans la table Services et la comparaison YAML dans le banc simulé. Les vingt fermetures GraphQL et Jupyter laissent zéro chargeur après chaque première collecte. Le retour hors ligne 52 → 53 → 52 après SIGKILL préserve les réglages, le fichier témoin et deux bases SQLite. L’empreinte SHA-256 du ZIP est `9634ba32d35c2f80fa0ed5527b18bcd7e3f4eb3926beafb155461003353bfb0b`, celle du JAR est `a48cf4bf1e724fec275cbf38ddd0fe5a13a8490c7ed2339f720a1da7374be63c`.

Le paquet local Jzedi 0.1.19 build 52 embarque Jzedi `429667e007` et PotPourri `ac73ea2`. Le binaire ARM64 complet passe le contrôle après reconstruction, puis la signature ad hoc, la licence du pont et le lanceur passent après extraction. Le JAR exact valide la suite Java, les détails et journaux Docker, les commandes Compose sur sélection, deux contextes Kubernetes, le second événement dans la table Services et la comparaison YAML dans le banc simulé. Après dix fermetures, les séries GraphQL et Jupyter se terminent sans chargeur. La quatrième fermeture GraphQL montre une rétention transitoire. Le retour hors ligne 51 → 52 → 51 après SIGKILL préserve les réglages, le fichier témoin et deux bases SQLite. Le build intègre le plafonnement de la progression à 99 % avant validation de l’archive de mise à jour. L’empreinte SHA-256 du ZIP est `5f3602d44d568c4cfbea3d9956e788c9715dc124382c52a86c91037223013303`, celle du JAR est `85e1bbbaf6649952c01531cf5e4a56094c2e2997f995cc2850197a40cb2c4bbc`.

Le paquet local Jzedi 0.1.19 build 51 embarque Jzedi `40d750eced` et PotPourri `6b520b9`. Après extraction, l’architecture ARM64, la signature ad hoc, la licence du pont et le lanceur passent les contrôles. Le JAR extrait passe la suite Java, la sélection Compose sur la socket simulée et la réception de deux événements dans la table Services sur l’API Kubernetes simulée. Les dix fermetures GraphQL et les dix fermetures Jupyter libèrent chaque fois leur chargeur. Le rejeu hors ligne 50 → 51 → 50 après SIGKILL préserve les réglages, le fichier témoin et l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `d9282f78b3f66a71dd75adfb946f3f4f050181b0b62dfc222c3ef552ce619a2f`, celle du JAR est `322256a484c80cffac846b2ef1e6f2eefc146df1b71cd40166aa6323ff86a607`.

Sur trois passages du build 51, Jzedi et dix workers confinés atteignent une empreinte physique cumulée médiane de 777,9 Mio (775,7 à 778,3 Mio). La création de la première base et le journal de démarrage arrivent en 0,537 s en médiane. Le banc relève aussi le temps jusqu’au point de contrôle de chaque plugin. La réactivité de l’interface et le lancement des JVM par l’IDE restent à mesurer.

Sur trois passages du build 52, Jzedi et dix workers occupent 776,4 Mio d’empreinte physique cumulée en médiane. Le CPU total sur une fenêtre de cinq secondes après ouverture atteint 2,38 % d’un cœur en médiane. Les copies du profil et des workers dans le banc occupent 2,22 Gio. Le budget provisoire du banc est de 850 Mio pour l’empreinte physique cumulée.

Le test de l’installateur remplace une application factice par le ZIP 51 dans un dossier jetable. Il vérifie la signature de l’application installée. Les tests de mise à jour couvrent aussi le téléchargement complet, tronqué, corrompu et trop grand avec un client HTTP simulé. Le correctif source garde le téléchargement Jzedi à 99 % au plus avant validation de la taille et de l’empreinte. Les vingt tests ordinaires passent avec une base SQLite en mémoire pour le test d’intégration. Le correctif d’affichage suit le build 51 dans l’historique de la branche.

Les contrôles locaux `script/test-sync-zed`, `script/test-jzedi-docker` et `script/test-jzedi-kubernetes` passent. Les deux scripts de Services utilisent un moteur Docker simulé et une API Kubernetes sur loopback. Le test natif de révocation entre deux projets factices passe avec six autres tests ciblés. Le test de lecture des contextes locaux reste désactivé sur le banc jetable.

Le paquet local Jzedi 0.1.19 build 50 embarque Jzedi `5ba10df70f` et PotPourri `2468ca2`. Le contrôle du binaire ARM64 et du ZIP signé ad hoc passe après reconstruction. Le JAR extrait passe la suite Java, la sélection du projet et du service Compose sur socket simulée, et la réception de deux événements dans la table Kubernetes simulée. La source PotPourri passe 82 tests Rust. Le test natif Jzedi sur deux projets factices valide la fermeture du panneau concerné lorsque la confiance est retirée. Le retour 49 → 50 → 49 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `7ecad3069c7860ddde5568de8a979d4a96b81e8652357e5c21be383072198e60`, celle du JAR est `f307be854131c893a90b7a1e9ae915076ab86228fcf4558d76f0a1d858c9687f`.

Le paquet local Jzedi 0.1.19 build 49 embarque Jzedi `775966c553` et PotPourri `475f3d1`. Après extraction, la signature ad hoc ARM64, la licence du pont et le lanceur passent la vérification. Le JAR embarqué passe la suite Java et le test de sélection et d’annulation GraphQL. Trois passages mesurent dix plugins confinés avec une empreinte physique cumulée médiane de 776,8 Mio. Le retour 48 → 49 → 48 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `c7be6f75e8548d3327922b36d32945e8b2b746f6b38d15dd74c981aba214391d`, celle du JAR est `0efbda49a47965c2cec49f08102a5d98b642d350e1de77ff9acf1b5de4d29b85`.

Le paquet local Jzedi 0.1.19 build 48 embarque Jzedi `9e0a5a5e30` et PotPourri `05f3888`. La vérification après extraction couvre la signature ad hoc ARM64, la licence du pont et le lanceur. Le JAR embarqué passe la suite Java et affiche l’écran d’attente de Jupyter Variables dans le banc isolé, sans diagnostic JVM. Les 82 tests Rust passent sur les sources du pont. Le retour 47 → 48 → 47 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `4478429169f13e24c1251b2350a7e00f1b29ce0e9f546f924a81931ff9ed687e`, celle du JAR est `afd0fbeee8917c0219d36e039ca8ca5ecc6c336c4a8f4f2931a22dc0163e6d04`.

Le paquet local Jzedi 0.1.19 build 47 embarque Jzedi `f1593d73bd` et PotPourri `efdd29d`. Après extraction, le paquet ARM64 passe la vérification de signature ad hoc, de licence et de lancement. Le JAR embarqué passe la suite Java et l’initialisation, le rafraîchissement et la fermeture du carnet Translation avec les JAR SQLite compacts dans un profil jetable. Une sonde du worker Rust atteint aussi l’état actif et rafraîchit le carnet avec le dossier privé du worker. Les 82 tests Rust du pont passent. Le retour 46 → 47 → 46 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `12ba93483e7effd969fdc0b5daa32c3e4c50c1dde45e9e47663d60cee1e79a71`, celle du JAR est `d306986db571f09a555737237598f3c6b00499e0820c9f04ee9ea22d27f33a7b`. L’automatisation graphique n’a pas pu rattacher le processus lancé dans le profil isolé. Les interactions GPUI du paquet restent à vérifier.

Le paquet local Jzedi 0.1.19 build 46 embarque Jzedi `c8ea0a05a3` et PotPourri `400a84d`. La signature ad hoc ARM64, la licence du pont et le lanceur sont vérifiés après extraction. Le rejeu Java du carnet utilise les deux JAR SQLite compacts déjà installés dans le banc. Le retour 45 → 46 → 45 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `13fdaaa223ab62a2276d32148fb59fe6fa1e7b4a08017a88e63548302bb18d44`.

Le paquet local Jzedi 0.1.19 build 45 embarque Jzedi `a7eb3a30dc` et PotPourri `b8e59be`. Le ZIP ARM64 et la signature ad hoc passent les contrôles après extraction. Le pont exact ouvre et rafraîchit le carnet Translation hors ligne, vérifie le cycle complet de la ConfigMap dans K3s jetable et passe la suite Java. Le retour 44 → 45 → 44 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `8bf0aa6689e4e396ad2b26ce3917a07ba3e3c88820a2ac0b0933897ccf56d5b6`.

Le paquet local Jzedi 0.1.19 build 44 embarque Jzedi `380b36e4a0` et PotPourri `d6766fd`. Le ZIP ARM64 et la signature ad hoc passent les contrôles après extraction. Le JAR extrait ouvre GraphQL hors ligne et passe la suite Java embarquée. Le retour 43 → 44 → 43 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `43acc9bf3e2957baedc59a1b964fbe01ed9d13625701eb81e882d77219bc71b4`.

Le paquet local Jzedi 0.1.19 build 43 embarque Jzedi `c0430501b1` et PotPourri `e3e5f0c`. Le ZIP ARM64 et la signature ad hoc passent les contrôles après extraction. Le JAR extrait affiche les détails du Dev Container sur la socket simulée et dans la VM Docker Linux jetable. Il applique deux instantanés YAML dans le banc simulé, puis vérifie sur K3s jetable deux modifications d’une ConfigMap précréée et, dans un autre essai, la création et la modification de cette ConfigMap. Le retour 42 → 43 → 42 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `dff1c21aa4d1ab367154c5635df84fc95da30dd7c6eb3b045789869f1f708c15`.

Le paquet local Jzedi 0.1.19 build 42 embarque Jzedi `f3bce5f43a` et PotPourri `5f53739`. La signature ad hoc ARM64 et la licence du pont sont vérifiées après extraction. Le JAR extrait affiche la comparaison Kubernetes sur API simulée et dans la VM K3s jetable. Le manifeste distant contient l’UID attribué par le serveur. Le retour 41 → 42 → 41 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `c5228c34ce9ae49f4a69329fe4657c32306fc4b6106454ce348be50fbb6218ab`.

Le paquet local Jzedi 0.1.19 build 41 embarque Jzedi `86653a179e` et PotPourri `dc26380`. La signature ad hoc ARM64 et la licence du pont sont vérifiées après extraction. Le JAR extrait affiche l’arbre Compose et les détails sur la socket simulée et dans la VM Docker Linux jetable en lecture seule. La VM supprime le conteneur témoin et s’arrête. Le retour 40 → 41 → 40 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `96727f42e438a000ef161ca0c5283e12d310f81001f90c1b4863e7ffb466329e`.

Le paquet local Jzedi 0.1.19 build 40 embarque Jzedi `a979dae833` et PotPourri `2003c05`. La signature ad hoc ARM64 et la licence du pont sont vérifiées après extraction. Le JAR extrait affiche cinq fenêtres Flutter sans SDK avec Dart épinglé, vérifie le cycle des règles CheckStyle, la reconnexion après le refus Kubernetes et la temporisation du faux proxy. Le retour 39 → 40 → 39 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `a82749cfc17d3ff63aa5410ecba136318fad4d7eb903d06bee9da0c9115e9efe`.

Le paquet local Jzedi 0.1.19 build 39 embarque Jzedi `7417e1c62d` et PotPourri `2623a1e`. La signature ad hoc ARM64 et la licence du pont sont vérifiées après extraction. Le JAR extrait passe les quatre états de détection des règles CheckStyle dans un projet jetable et l’ouverture de Flutter Inspector. Le retour 38 → 39 → 38 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `adfa129324b69743e48ae45d37a288d4bfda61b1d07538394aae6d68fa451559`.

Le paquet local Jzedi 0.1.19 build 38 embarque Jzedi `810e93778a` et PotPourri `54bd289`. La signature ad hoc ARM64 et la licence du pont sont vérifiées après extraction. Le JAR extrait affiche l’écran vide de Flutter Inspector, vérifie les bascules de Dart, applique les réglages Docker sur la socket simulée et rejoue la confirmation Kubernetes sur l’API simulée. Le retour 37 → 38 → 37 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `b63287246fa420495b637cbd83db9ce5fb0797a5ce34f0920b295e198d9e78e8`.

Le paquet local Jzedi 0.1.19 build 37 embarque Jzedi `13f9a507ea` et PotPourri `6716647`. Les contrôles après extraction vérifient la signature ad hoc ARM64 et la licence PotPourri. Le JAR extrait passe l’ouverture de Dart Analysis et ses deux bascules dans le banc isolé. Le rejeu hors ligne 36 → 37 → 36 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `96932e337ec1b5580d80dd9a232206cfaee1ae0db768c989736817a51c0323d2`.

Le paquet local Jzedi 0.1.19, build 36, embarque Jzedi `8107388698` et PotPourri `900e39a`. La signature ad hoc ARM64 et la licence PotPourri ont été vérifiées après extraction. Le rejeu hors ligne 35 → 36 → 35 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. Le pont Java extrait du ZIP passe le formulaire Docker sur une socket simulée et la confirmation de suppression du pod Kubernetes dans le banc simulé puis sur le cluster K3s jetable. Le compte du cluster peut supprimer uniquement le pod témoin. L’empreinte SHA-256 est `f15af523c0ae871ef73e0e625e9cd9fc552c28bc494e9ba7f94044a2e78ac83b`.

Le paquet local Jzedi 0.1.19, build 35, embarque Jzedi `378509db3e` et PotPourri `7b6fd91`. La signature ad hoc et la licence PotPourri sont vérifiées après extraction. Le rejeu hors ligne 34 → 35 → 34 après SIGKILL préserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java extrait du ZIP affiche un second événement K3s dans la table Services sans réouverture ni actualisation, avec le compte en lecture seule du cluster jetable. L’empreinte SHA-256 est `9dc97add5a876086c162a6b4203d3cbcde4dd20c97c73dd1827556f601315229`.

Le paquet local Jzedi 0.1.19, build 34, reprend le binaire Jzedi `1ddcec595d` et le pont PotPourri `50bd919` avec le correctif de paquet `2cc33d3b1b`. Le ZIP ARM64 contient la licence PotPourri vérifiée après extraction et porte une signature ad hoc. Le rejeu hors ligne 33 → 34 → 33 après SIGKILL préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `43228071857e4a3b01d7dcb875a2fd31935ebb9aa99a56f3c697ae2573edef34`.

Le paquet local Jzedi 0.1.19, build 33, embarque Jzedi `1ddcec595d` et PotPourri `50bd919`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 32 → 33 → 32 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java embarqué correspond octet pour octet au résultat de compilation et les 75 tests Rust du pont passent avec les scénarios JVM activés. L’empreinte SHA-256 est `ded8830316a1d5c7a2fc83837092f4d16e444a1f9dddc45da00eb13c1cbed2d0`.

Le paquet local Jzedi 0.1.19, build 32, embarque Jzedi `26503d2cdf` et PotPourri `192e69f`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 31 → 32 → 31 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java extrait du paquet lit le journal du pod simulé et connecte simultanément deux contextes Kubernetes distincts. Chaque contexte garde son namespace et la déconnexion du second laisse le premier connecté. L’empreinte SHA-256 est `334b8e7e6ae9ba5a8061cece2a36f1793ade41f43535031c3a7e89192e4c40c7`.

Le paquet local Jzedi 0.1.19, build 31, embarque Jzedi `57473c0a51` et PotPourri `421dfaa`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 30 → 31 → 30 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java embarqué confirme le parcours Docker sur le moteur Linux jetable. **Non** ne transmet aucune requête de suppression, puis **Oui** supprime le conteneur témoin. L’empreinte SHA-256 est `4373be68a2c0b30fa78c854d2829b3eed097c2b696a928280117020f2725d7ba`.

Le paquet local Jzedi 0.1.19, build 30, embarque Jzedi `49dd6a4b34` et PotPourri `a7685cb`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 29 → 30 → 29 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java embarqué passe les bascules PlantUML et Key Promoter X, le filtre Docker des conteneurs arrêtés et le parcours des deux contextes Kubernetes simulés. L’empreinte SHA-256 est `625edbdca4c6789180b6ec6e65e8f3c57715a7b51015587ec88b21fd5a866e74`.

Le paquet local Jzedi 0.1.19, build 29, embarque Jzedi `ed4ac2ba68` et PotPourri `9093ca1`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 28 → 29 → 28 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. Le pont Java embarqué passe le filtre Docker des conteneurs arrêtés ainsi que les réglages Kubernetes avec Annuler et Appliquer. L’empreinte SHA-256 est `d3b78a93ff2c0a0916e701ff5867067b9537c28b7e5110bd177e08d9f705ba9d`.

Le paquet local Jzedi 0.1.19, build 28, embarque Jzedi `e384bd16fe` et PotPourri `91e5a76`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 27 → 28 → 27 après SIGKILL conserve les réglages et l’intégrité des bases SQLite globale et stable. L’empreinte SHA-256 est `6dd82f0fed4f17ba85a79c10ed6aa3e3eddb63bacbc33920a26333c26eb871db`. Avec Docker, Kubernetes et Key Promoter X dans trois workers confinés distincts, la somme médiane des empreintes physiques de l’IDE et des JVM est de 403,8 Mio sur trois passages.

Le paquet local Jzedi 0.1.19, build 27, embarque Jzedi `f4fcc8dbb6` et PotPourri `a8eb48f`. Avec son pont Java, le banc vérifie les réglages Kubernetes, le journal d’un vrai pod du cluster jetable et la reconnexion Docker après un refus du moteur simulé. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 26 → 27 → 26 conserve les réglages et l’intégrité des deux bases SQLite après SIGKILL du build 27. L’empreinte SHA-256 est `b35045bc2865d55b5512c3e4b1839a7217678046b1cda3417e48ebd2beba5694`.

Le paquet local Jzedi 0.1.19, build 26, embarque Jzedi `a1b5a11c6d` et PotPourri `50ff01b`. Il affiche et ferme le manifeste YAML du pod en lecture seule. Le rejeu du plugin vérifie aussi le journal des événements du namespace avec le JAR embarqué. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 25 → 26 → 25 préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `646e9ae6f55f395ac3eb92bdd4f98b49f88b8c1fa0709089d93623fb469c0d81`. Avec `--kill-upgraded`, le build 26 a reçu SIGKILL après l’initialisation du profil. Les réglages et les deux bases SQLite sont restés intacts après l’arrêt et au redémarrage du build 25.

Le paquet local Jzedi 0.1.19, build 25, embarque Jzedi `42448b410a` et PotPourri `7ed2732`. Le scénario isolé lit puis ferme l’onglet de journaux du pod avec le pont Java embarqué. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 24 → 25 → 24 préserve les réglages et l’intégrité des deux bases SQLite. L’empreinte SHA-256 est `ec5df3ad18e11527743f7fe1c0f984f32120574f7619bf17af8ee92a57258a08`.

Le paquet local Jzedi 0.1.19, build 24, embarque Jzedi `f8e4385` et PotPourri `c453eb8`. Il inclut le remplacement atomique des archives installées et l’affichage des détails du pod Kubernetes. Le lanceur ARM64 répond à `--help`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu hors ligne 23 → 24 → 23 conserve le fichier de réglages et vérifie l’intégrité des bases SQLite globale et stable à chaque étape. L’empreinte SHA-256 est `7207c337ca8b9656d8a2de39ccb7b512ed718e56ef60694dbe3e15f033910fe4`. La comparaison graphique et la signature de distribution restent ouvertes.

Le paquet local Jzedi 0.1.19, build 23, embarque Jzedi `a954783` et PotPourri `ff53438`. Le ZIP et la signature ad hoc passent les contrôles après extraction. Le rejeu 22 → 23 → 22 utilise un profil sans réseau et conserve les réglages ainsi que l’intégrité des deux bases SQLite. L’empreinte SHA-256 du ZIP est `8d5cf34365f0c80a90f8fd720aba0bd97a68af477304c5a8643eb018b1327d7b`. Les validations graphiques et la notarisation restent ouvertes.

Le paquet local Jzedi 0.1.19, build 22, utilise Jzedi `4f7fdfe` et PotPourri `cf47556`. Il conserve sa signature ad hoc après extraction et le lanceur répond à `--help`. Les builds 21, 22 puis 21 démarrent hors ligne sur un profil jetable et conservent le fichier de réglages témoin. Les bases SQLite globale et stable passent le contrôle d’intégrité après chaque démarrage.

Le paquet local Jzedi 0.1.19, build 21, intègre PotPourri `dccd2f2`. Le script de paquet a vérifié le ZIP, les ressources, la signature ad hoc après extraction et le lanceur via `--help`. Les tests des deux clients natifs passent sur leurs simulateurs. Les contrôles graphiques du pont, l’installation sur un profil neuf, la migration, le retour arrière, la signature de distribution et la notarisation restent ouverts.

`script/benchmark-jzedi-startup-mac` mesure trois démarrages du binaire local, chacun sur un profil jetable sans réseau ni extension chargée. La médiane jusqu’au journal de démarrage et à la création de la base globale est de 790 ms. Après une seconde, le RSS médian est de 119,75 Mio et l’empreinte physique médiane `vmmap` de 42,0 Mio. Le premier lancement a pris 2 119 ms. Les résultats incluent la variabilité du cache système. Trois mesures simultanées avec le banc Docker et Kubernetes atteignent une somme médiane de 360,5 Mio d’empreinte physique pour l’IDE et deux JVM confinées. La mesure des JVM gérées par Jzedi et les budgets restent ouverts.

**Mises à jour de Zed.** Pour chaque intégration, noter la révision amont et les adaptations locales, compiler sur une branche dédiée, comparer les captures Islands et rejouer ouverture de projet, extension Zed, serveur de langage, débogage, Git, Marketplace et Services. Vérifier que la copie de PotPourri correspond à la révision documentée. Conserver le dernier paquet validé pour le retour arrière.

### État local des extensions

| Domaine | Vérifié localement | Prochaine vérification |
| --- | --- | --- |
| Services | Les branches ouvertes restent dépliées après actualisation, ajout ou retrait. Les actions de connexion ne sont pas rejouées. | Actualiser les branches à la réception des événements asynchrones du fournisseur. |
| Événements Services | Deux projets dans une JVM valident le signalement au bon hôte et la conservation de la sélection. Le panneau interroge le pont en arrière-plan lorsqu’il affiche Services. | Vérifier en direct l’actualisation, la navigation et la fermeture du panneau GPUI. |
| Docker | Le plugin 262.13037.25 se connecte à la socket simulée, affiche fixture-app, se déconnecte et peut être rouvert dans la même JVM. | Compléter le DSL Swing pour ouvrir le tableau de bord, puis vérifier les détails, les journaux, le rendu GPUI et un moteur jetable. |
| Kubernetes | Le plugin officiel 252.28539.170 applique la configuration renvoyée par le faux kubectl. La branche d’attente apparaît sans clic Refresh. | Faire apparaître le contexte, puis vérifier les namespaces et la suite du parcours sur un cluster jetable. |
| Dépendances | Les fenêtres résolvent les modules installés, affichent les archives avant accord et gardent une copie pour la session. | Vérifier les conflits de versions et signaler les dépendances manquantes avant le lancement. |
| Mémoire | Sur trois essais locaux de 30 actualisations sans commandes externes, les médianes de mémoire physique sont de 54,2 Mio pour une JVM partagée et de 44,7 et 50,5 Mio pour deux JVM dédiées. | Mesurer un projet TypeScript indexé et les services connectés sur une durée prolongée. |

Le mode **Open with Commands** utilise une JVM dédiée. Le mode partagé désactive le lancement via `GeneralCommandLine`. La JVM ne constitue pas un bac à sable. Les essais de plugins tiers ci-dessus ont utilisé un environnement macOS isolé sans accès réseau.

## Lot 0.1.18 — Recherche en ligne

- Interroger le catalogue JetBrains par nom, filtrer par IDE et parcourir les pages avec les fiches et les liens officiels.
- Vérifier les paquets gratuits à l’installation et séparer les actions Java expérimentales des commandes natives.
- Conserver les onglets locaux **Tested** et **Installed** disponibles hors ligne.

## Lot 0.1.17 — Catalogue PotPourri

- Rechercher cinq plugins compatibles depuis **Settings → Plugins → Open Marketplace** ou **Tools → Plugin Marketplace**.
- Installer depuis JetBrains après vérification SHA-256 et retrouver les plugins dans **Installed**.
- Lancer les neuf transformations natives de String Manipulation, choisir un thème ou désinstaller un paquet.

## Lot 0.1.16 — Paramètres des plugins

- Ouvrir les actions IntelliJ, l’import de thèmes, la démo et le catalogue Zed depuis **Settings → Plugins**.
- Accéder à la version testée de String Manipulation sur le Marketplace depuis cette page.

## Lot 0.1.15 — Plugins du Marketplace

- Charger les ZIP avec plusieurs JAR et rechercher les actions par nom ou mode d’exécution.
- Associer neuf transformations de String Manipulation aux commandes de l’éditeur Rust, avec annulation.
- Importer les 32 variantes statiques détectées dans Material Theme UI 14.3.1.
- Suite prévue — conserver les actions natives entre les sessions, diagnostiquer les API Java manquantes avant lancement et étendre la compatibilité Editor et Document.

## Lot 0.1.14 — Actions IntelliJ à la demande

- Lire le fichier actif avec un sous-ensemble de PSI et afficher le résultat Swing dans GPUI.
- Lancer Java uniquement pendant une action et mesurer le pic mémoire sur le même scénario.
- [Essai, limites et mesures](docs/intellij-bridge.md).
- Suite prévue — vérifier des plugins compilés avec le SDK IntelliJ, puis étendre les API selon les appels manquants.

## Lot 0.1.13 — Premier import de plugins IntelliJ

**Tools → Import IntelliJ Theme…** ou **Extensions → Import IntelliJ Theme…** accepte un JAR ou un ZIP de plugin. Après confirmation, choisir le thème suffixé `(IntelliJ)`. Jzedi écrit le thème converti dans son dossier de thèmes utilisateur. Réimporter le même identifiant de plugin propose de remplacer les données existantes.

- Le module [PotPourri](https://github.com/bastiencantet/PotPourri) lit les déclarations [themeProvider](https://plugins.jetbrains.com/docs/intellij/themes.html), les palettes et les schémas de coloration XML dans le JAR du descripteur. Il convertit les propriétés prises en charge en JSON natif. Aucune classe Java ne s’exécute.
- Les icônes, styles spécifiques à Swing, thèmes hérités et ressources réparties sur plusieurs JAR ne sont pas reproduits intégralement. Les plugins qui étendent les inspections, le débogueur ou les outils Git par code ne fonctionnent pas avec cet importeur.
- Vérification depuis le dépôt PotPourri avec `cargo test --locked -p potpourri --lib`. Pour un thème local contenant une couleur de mot-clé et un fond d’éditeur, utiliser `JZEDI_TEST_THEME=/path/to/plugin.jar cargo test --locked -p potpourri --lib local_plugin -- --ignored --nocapture`. Copilot Dark Theme et Xcode-Dark ont servi au contrôle local. Aucun de ces plugins n’est redistribué.

### Suite de la compatibilité

1. Lire les extensions déclarées dans les descripteurs pour détailler les fonctionnalités importables et celles qui manquent. Ajouter les modèles de code et les raccourcis avec aperçu des conflits.
2. Pour les plugins de langage, identifier les serveurs LSP autonomes et les adaptateurs déjà disponibles dans Zed. Tester un serveur à la fois sur un projet de référence.
3. Évaluer un processus JVM facultatif pour un plugin précis. Mesurer mémoire, latence, dépendances et version de la plateforme IntelliJ requise avant d’étendre le périmètre. Une JVM seule ne fournit ni les services de projet, ni le PSI, ni l’interface Swing de l’IDE.

## Lot 0.1.12 — Ouverture directe des worktrees

- Chaque worktree local possède sa propre entrée dans les projets récents et sur l’écran d’accueil. Le nom du projet suit le dossier ouvert. L’historique des discussions garde le regroupement par dépôt.
- Le déplacement vers une nouvelle fenêtre privilégie les dossiers du dernier espace actif. L’ouverture directe d’un worktree imbriqué évite que le dossier parent le récupère avant la fin de son analyse.
- Sept tests ciblés passent. Le contrôle macOS a vérifié le chemin de `checkout.ts` dans le dépôt principal, un worktree voisin rouvert depuis les projets récents et un worktree imbriqué ouvert depuis le sélecteur de dossiers.

## Lot 0.1.11 — Worktrees Git

- Le menu **Git → Worktrees** ouvre le sélecteur natif de Zed. La barre de titre affiche par défaut le worktree et la branche séparément. Le réglage `title_bar.show_worktree_name` permet de masquer le sélecteur.
- Dans le sélecteur, choisir un worktree existant pour basculer ou saisir un nom pour en créer un. Le dossier principal est identifié par **Main Worktree** dans la barre de titre.
- 22 tests ciblés passent. Sur macOS, un aller-retour entre le worktree principal et un dossier lié à `fix/shipping` a préservé la modification locale du fichier TypeScript sur `main`.
- Prochaine étape possible pour rejoindre [WebStorm](https://www.jetbrains.com/help/webstorm/use-git-worktrees.html) sur les dépôts multiples, un onglet Git persistant regroupant les worktrees par dépôt avec leurs états de verrouillage et de nettoyage.

## Lot 0.1.10 — Mises à jour macOS Apple Silicon

- Installer une première fois le ZIP de la 0.1.10 dans un dossier Applications accessible en écriture. Les anciens ZIP ne savent pas encore récupérer les nouvelles versions.
- Au démarrage, puis toutes les heures, l’application autonome consulte la [dernière version stable de Jzedi](https://github.com/bastiencantet/Jzedi/releases/latest). Pour désactiver la vérification périodique, décocher Auto Update dans les réglages ou définir `"auto_update": false`. La commande **Jzedi → Check for Updates** reste disponible. Depuis un binaire de développement, elle ouvre les versions GitHub.
- L’application vérifie la taille et le SHA-256 fournis par GitHub, la version, l’identifiant, les exécutables arm64 et la signature macOS. Elle prépare le nouveau bundle sur le même volume avant l’échange atomique. Le bouton **Restart to Update** laisse le choix du moment du redémarrage.
- Pour publier, incrémenter `JZEDI_VERSION`, exécuter `script/package-jzedi-mac` avec un numéro de build croissant et joindre `Jzedi-macOS-arm64-X.Y.Z.zip` à la version stable `vX.Y.Z` sur GitHub. Joindre le ZIP avant publication. Les versions préliminaires sont ignorées.
- La distribution actuelle repose sur la sécurité du dépôt GitHub. La signature ad hoc vérifie l’intégrité du bundle sans authentifier son éditeur. La signature Developer ID et la notarisation Apple restent à mettre en place.

## Lot 0.1.9 — Composants Islands

- Les onze modules de [ui::islands](crates/ui/islands) centralisent les dimensions, la typographie, les boutons, les cases à cocher, les champs, les listes déroulantes, les onglets, les arbres, les barres d’outils, les menus flottants et les infobulles.
- Les composants GPUI partagés, Project, Changes et la barre du diff utilisent ces règles. À la taille de référence de 13 px, les contrôles compacts mesurent 24 px et les contrôles standard 28 px. Les dimensions suivent la taille de police de l’interface.
- Les 86 tests de `ui` et les 155 tests de `git_ui` passent avec `cargo test --locked -p ui -p git_ui --lib`. La vérification manuelle couvre les thèmes clair et sombre, le zoom et la sélection de fichiers Git.
- Prochaine étape sur les vues spécialisées qui définissent encore leurs propres dimensions et couleurs. Comparer les captures à taille égale avec WebStorm, en priorité pour les panneaux étroits et les blocs de diff de hauteurs différentes.

## Lot 0.1.8 — Comparaison de fichiers

Le premier objectif est de rendre la comparaison d’un fichier aussi lisible que dans le [Diff Viewer de WebStorm](https://www.jetbrains.com/help/webstorm/differences-viewer.html). Références de code dans IntelliJ Community [SimpleDiffViewer](https://github.com/JetBrains/intellij-community/blob/eed247312426f3742667e6f77cd10d8168cfad82/platform/diff-impl/src/com/intellij/diff/tools/simple/SimpleDiffViewer.java) et [DiffDividerDrawUtil](https://github.com/JetBrains/intellij-community/blob/eed247312426f3742667e6f77cd10d8168cfad82/platform/diff-impl/src/com/intellij/diff/util/DiffDividerDrawUtil.java).

- Depuis Changes, ouvrir un fichier avec Entrée ou ⌘D (Ctrl+D sous Linux avec le profil JetBrains). Le menu contextuel propose aussi Show Combined Diff. Les comparaisons par section de l’index conservent leur base Git.
- Comparer la révision Git et la copie locale, naviguer entre les différences, replier le contexte inchangé et basculer entre les vues côte à côte et unifiée.
- Afficher les numéros de ligne au centre et relier les blocs colorés. Les lignes modifiées sont bleues, les ajouts verts et les suppressions grises.
- Dans le diff par fichier côte à côte, le chevron central restaure la version d’origine du bloc sélectionné. Le verrou de lecture seule masque ces commandes.
- Les 155 tests de la bibliothèque `git_ui` passent. Le contrôle macOS a couvert les thèmes clair et sombre, le défilement synchronisé, le redimensionnement, le double-clic de réinitialisation, la navigation et la restauration de trois types de blocs. Après annulation puis sauvegarde, le fichier TypeScript est identique à la copie initiale.
- Restent à traiter l’alignement indépendant des blocs de hauteur différente, les options de comparaison des espaces et des fins de ligne et les différences de découpage des mots. La vue combinée conserve son organisation multifichier.

## Lot 0.1.7 — Fenêtre Commit et arbre Changes

La référence est [ChangesViewManager](https://github.com/JetBrains/intellij-community/blob/eed247312426f3742667e6f77cd10d8168cfad82/platform/vcs-impl/src/com/intellij/openapi/vcs/changes/ChangesViewManager.kt) et le [groupe d’actions VCS](https://github.com/JetBrains/intellij-community/blob/eed247312426f3742667e6f77cd10d8168cfad82/platform/vcs-impl/resources/META-INF/VcsActions.xml) d’IntelliJ Community. Jzedi utilise GPUI et le moteur Git de Zed. Les sept paires d’icônes claires et sombres sont référencées dans `assets/icons/jzedi_changes/NOTICE`.

- La barre horizontale actualise le dépôt local, propose Rollback avec confirmation pour les fichiers suivis, ouvre le diff et permet de grouper, développer ou réduire l’arbre.
- Les sections et dossiers affichent le nombre de fichiers en texte secondaire. Les cases agissent sur l’index Git.
- Le formulaire sépare Amend et les actions de commit. Commit and Push… crée le commit local avant de demander confirmation pour le push. Annuler à cette étape conserve le commit local.
- Les listes de changements nommées, le déplacement de fichiers entre listes, Shelf et le graphe du Log restent à réaliser. Le regroupement par dossier et l’index Git ne couvrent pas ces fonctions.

Les 154 tests de la bibliothèque `git_ui` passent, dont le test ajouté dans Jzedi pour le repli, le dépliage et la disponibilité de Rollback. Sur macOS, les deux sections du dépôt de démonstration se replient puis réaffichent les cinq fichiers. Aucun push réel n’a été exécuté.

## Lot 0.1.6 — Jzedi

Atelier prend le nom de Jzedi. Le lanceur macOS est `Jzedi.app` et le binaire est `jzedi`. Les installations macOS existantes réutilisent les anciens dossiers de configuration et de données lorsque les dossiers Jzedi correspondants sont absents. Les anciens noms de thèmes restent acceptés.

## Lot 0.1.5 — Changes, Log et commit

Le panneau Git s’ouvre par défaut à gauche. Changes regroupe les fichiers suivis et les fichiers sans suivi dans deux sections. Le bouton de regroupement permet de passer de l’arborescence à la liste à plat. Les cases modifient l’index Git. Le menu Git ouvre directement Changes, Commit ou Log. Le profil JetBrains affecte ⌘K au message de commit sur Mac.

Le diff du projet s’ouvre dans un onglet Changes. Les commandes de navigation précèdent les compteurs. Les contrôles de chaque bloc de code utilisent des icônes avec infobulles. Le formulaire de commit affiche la sélection et la case Amend. Lorsque l’index est vide, Commit Tracked inclut les modifications des fichiers suivis. Le push reste une action séparée.

Les 153 tests de la bibliothèque `git_ui` passent. Le contrôle macOS utilise un dépôt TypeScript jetable avec un fichier indexé, trois fichiers suivis modifiés et un fichier sans suivi. Vérifications effectuées sur le panneau, le diff côte à côte, le passage par Log et le retour au brouillon par ⌘K. La sélection puis la désélection de `cart.ts` ont été contrôlées dans l’index avec `git status`.

## Lot 0.1.4 — Jonction Project / éditeur

La capture Retina de 0.1.3 montrait une séparation verticale mais des coins carrés aux deux extrémités. GPUI limite le contenu à un rectangle et les fonds des enfants recouvraient les coins. Le rendu peint désormais les quatre découpes de chaque surface après son contenu. L’onglet actif a un fond entouré d’un contour arrondi et un espace au-dessus et au-dessous, comme dans le [visuel Islands de JetBrains](https://blog.jetbrains.com/wp-content/uploads/2025/12/softer.gif).

Le fil d’Ariane appartient aussi à la surface de l’éditeur. Il reprend le fond de sa barre d’outils pour que les deux coins inférieurs restent visibles. Vérifié en Islands Dark sur macOS Retina dans l’application extraite du ZIP 0.1.4 (build 6), avec Project et deux fichiers ouverts.

## Lot 0.1.3 — Design system avant les fonctionnalités

La cible visuelle est **Islands sur macOS**. Les polices Inter (interface) et JetBrains Mono (éditeur) sont fournies avec l’application. Les variantes claires et sombres des icônes Run, Debug, Stop, Git, Search et Settings reprennent les SVG d’IntelliJ Community. Le convertisseur importe aussi les états de survol, de pression, de sélection et les couleurs de la gouttière depuis les thèmes et schémas de l’éditeur. Les panneaux Project et éditeur sont séparés par un espace de 6 points. Le rayon des panneaux est de 10 points et le trait de l’onglet actif mesure 4 points.

Le bundle ARM64 0.1.3 a été ouvert sur macOS avec le projet `p-limit`. Les captures montrent les deux thèmes et la recherche « index » dans Search Everywhere. Le premier résultat ouvre `index.js` avec Entrée.

Pour valider la suite, ouvrir le même projet dans WebStorm et Jzedi à la même taille de fenêtre et au même zoom. Comparer d’abord Project, les onglets et la barre d’outils, puis les menus, Search Everywhere et Settings en clair et sombre. La comparaison doit aussi couvrir une petite fenêtre, un projet sans fichier ouvert et des noms de fichiers longs. La couverture des fonctionnalités WebStorm se poursuit après ce contrôle visuel.

## Priorité V1 — validation écran par écran

La référence est WebStorm 2026.3 sur macOS. Le point de départ est le ZIP Atelier 0.1.0, contrôlé sur `p-limit` au commit `a8a6fbe`, avec `index.d.ts` et `index.js` ouverts en Islands Dark. La capture JetBrains montre un autre projet et une autre taille de fenêtre. Elle documente la disposition des outils. Les mesures de police, d’espacement et de couleur exigent deux captures prises dans les mêmes conditions. [Fenêtre WebStorm annotée](https://resources.jetbrains.com/help/img/idea/2026.3/ws_mainWindow_dark.png) · [Guide de l’interface](https://www.jetbrains.com/help/webstorm/guided-tour-around-the-user-interface.html)

La colonne centrale décrit le code du lot 0.1.2. Les contrôles macOS réalisés sur les versions précédentes figurent sous le tableau. La dernière colonne indique ce qui reste à comparer ou à vérifier dans ce lot.

| Écran ou interaction | Changements intégrés dans le code | Écart et scénario de validation |
| --- | --- | --- |
| Fenêtre de travail | Le dock du bas peut s’étendre sous Project et l’éditeur avec `bottom_dock_layout = full`. | Ouvrir puis redimensionner Run, Terminal et Debug. Fermer et rouvrir le projet avec chaque disposition choisie par l’utilisateur. Mesurer les limites du dock avec une fenêtre étroite. |
| Rails de fenêtres d’outils | Le menu **Tool Windows** du rail gauche liste les panneaux activés dans leur dock courant, même sans bouton individuel. La sélection ouvre et focalise le panneau. | Masquer un bouton, déplacer l’outil vers un autre dock et le rouvrir via le menu au clavier. Vérifier la réouverture après redémarrage et le retour clavier à l’éditeur. |
| Barre principale | Sélecteur de projet avec initiales et nom, actions Run et Debug, infobulles avec raccourcis actifs. Run relance la dernière tâche et son Stop arrête le débogueur. | Séparer le choix d’une configuration de son lancement. Choisir B pendant que A tourne, puis vérifier quelle session s’arrête. Garder accessibles projet, branche, exécution et recherche à largeur réduite. |
| Panneau Project | Le sélecteur passe entre **Project** et **Open Files**. La vue des fichiers ouverts active l’onglet sélectionné. | Tester la navigation entre plusieurs volets, puis masquer et rouvrir Project depuis un fichier imbriqué. Vérifier que la vue, la sélection, le défilement et l’expansion des dossiers sont conservés. |
| Bande d’onglets et gouttière | Les onglets de l’éditeur ont des coins supérieurs arrondis, des libellés plus espacés et un soulignement d’accent sur l’onglet actif. | Comparer les états actif, modifié et épinglé, le défilement sur une longue rangée et le glisser-déposer. Tester fermeture d’onglet et point d’arrêt dans la gouttière. |
| Fil d’Ariane de l’éditeur | Le fil d’Ariane existant apparaît en bas de chaque volet. Le clic ouvre la structure du fichier et le clic droit copie son chemin. | Tester deux volets, un fichier sans symboles et l’ouverture de Run. Sélectionner un symbole et vérifier la destination. Évaluer un chemin global qui suit le volet actif et la navigation par dossiers. |
| Search Everywhere | Onglets **All**, **Classes**, **Files**, **Symbols** et **Actions**, champ en dessous, résultats avec icône et chemin ou catégorie, raccourcis actifs en bas. **Classes** filtre classes, interfaces, enums et structures renvoyées par le serveur de langage. | Vérifier le double Maj sur clavier physique, la conservation de la requête lors du changement de portée et la navigation depuis chaque onglet. Tester une recherche vide, un nom dupliqué et l’annulation par Échap. La recherche de contenu, les filtres par type et la portée externe restent à comparer. [Search Everywhere dans IntelliJ IDEA](https://www.jetbrains.com/help/idea/searching-everywhere.html) |
| Menus de l’éditeur et Refactor This | Le menu de refactorisation expose les opérations proposées par le serveur de langage. | Comparer les commandes disponibles selon le fichier, le regroupement et les raccourcis. Tester trois opérations proposées et un état sans résultat. Vérifier focus et position du curseur après fermeture. |
| Fenêtre Run | La console par tâche présente le nom, la relance, l’arrêt et l’état. Le dernier contrôle macOS a interrompu une tâche de 180 secondes. Après un arrêt par signal, l’état reste « Exit status unavailable ». | Distinguer une annulation demandée d’une absence de code de sortie. Lancer deux tests Jest ou Vitest dont un échoue, ouvrir sa ligne et relancer ce seul test. Vérifier qu’une commande shell ordinaire garde sa console. |
| Debug et configurations | Les actions Debug utilisent les adaptateurs existants. L’édition d’une configuration passe par JSON. | Créer une configuration Node depuis l’interface, rouvrir le projet et déboguer sur un point d’arrêt. Changer de frame et vérifier les variables et l’emplacement source. Comparer les vues pendant une session réelle. |
| Réglages | Recherche et catégories à gauche, en-tête fixe **Catégorie › Section**, contenu plus compact, chemin des sous-pages et retour accessible. Les portées utilisateur et projet restent accessibles. | Tester la recherche, un état vide, le retour d’une sous-page et la navigation au clavier. Modifier un réglage au niveau projet, redémarrer et vérifier sa valeur. Comparer la densité à largeur minimale. |
| Accueil sans projet | Création et ouverture d’un dossier local, ouverture d’un projet, clonage, liste des récents et accès aux réglages. | Sur un profil vierge, annuler puis confirmer une création, fermer et rouvrir le projet depuis les récents. Vérifier aussi un chemin invalide et l’affichage quand la liste est vide. |

### Vérification visuelle de la V1

Conserver la version de chaque IDE, les dimensions de fenêtre en **points macOS**, le facteur Retina, les polices et leur taille, le thème ainsi que la disposition des panneaux. Ouvrir le même fichier à la même ligne avec les mêmes onglets. Faire un premier passage avec un seul éditeur, un deuxième avec Run ouvert, un troisième avec deux volets et une fenêtre étroite. Reprendre ensuite les états sélectionné, survolé, désactivé et sans focus en clair et en sombre.

Pour chaque paire de captures, mesurer les hauteurs de barre et d’onglet, la largeur des rails, l’alignement de la première ligne de code et les limites de Run et Project. Consigner les écarts en points et joindre le scénario clavier correspondant. La mesure des écarts en points et la validation de chaque parcours restent ouvertes jusqu’à la comparaison sur un même profil d’affichage.

## Jalons et critères de sortie

| Jalon | Chantier | Vérification de sortie |
| --- | --- | --- |
| M0 · Socle | Fork indépendant, profil Jzedi, thèmes clair et sombre, menus, fenêtres d’outils et Search Everywhere | Sur macOS, ouvrir un projet, changer de thème, retrouver un fichier, un symbole et une action, rouvrir le projet avec sa disposition |
| M1 · TypeScript quotidien | React et Node.js, complétion, navigation, usages, import automatique, renommage, diagnostics, corrections, ESLint et Prettier | Dans un monorepo pnpm, ouvrir un composant React, renommer un export entre packages et faire passer les tests et le lint |
| M2 · Exécution et tests | Configurations persistantes, scripts npm, Node et navigateur, Vitest/Jest, Playwright, navigation vers les échecs | Lancer un test depuis le code, lire la pile, rouvrir le fichier à la ligne en cause, poser un point d’arrêt et inspecter une valeur |
| M3 · Git et outillage web | Diff, staging partiel, commits, branches, historique, résolution de conflits, requêtes HTTP, base de données, conteneurs et distant | Préparer un commit partiel, résoudre un conflit, lancer une requête HTTP et reprendre le même projet dans un Dev Container |
| M4 · Java | JDT LS, Maven et Gradle, JUnit, debugger Java, navigation et refactorings Java | Sur un projet multi-module, passer de l’usage à la définition, renommer un symbole, exécuter JUnit puis inspecter une variable dans le debugger |
| M5 · Extensions IntelliJ ciblées | Lancer des inspections et outils compatibles hors processus, présenter diagnostics et corrections dans Jzedi | Choisir un plugin précis, comparer ses résultats à ceux du même plugin dans IntelliJ, puis vérifier le redémarrage du processus après une erreur |
| M6 · Distribution | Paquets signés, mises à jour, profils de migration, tests macOS puis Linux et Windows | Installer sur un profil neuf, migrer les raccourcis, valider le catalogue Zed et mettre à jour en conservant les réglages |

Le build de développement macOS est installé. Sur un projet JavaScript témoin, le thème clair Jzedi se charge, les réglages s’ouvrent sous le nom Jzedi, Search Everywhere ouvre un fichier récent et la tâche de test lancée depuis la barre d’outils termine avec succès. Sur macOS, les raccourcis directs fichiers et actions fonctionnent dans le projet de vérification. Les tâches intégrées lancent et terminent une suite Jest et une suite Vitest dans deux projets témoins. Ces vérifications couvrent une partie de M0 à M2. Les critères du tableau restent les objectifs de validation du produit. La parité WebStorm se mesure scénario par scénario, notamment pour l’extraction de composants, les déplacements avec mise à jour des imports et les refactorings transverses.

Sur macOS, le contrôle du 8 décembre 2026 a ouvert le dépôt JavaScript p-limit avec deux onglets. La fenêtre affiche la branche, les pictogrammes de fichiers, l’arborescence et le chemin de l’éditeur. La tâche de vérification syntaxique lancée depuis Run s’est terminée avec l’état Succeeded. La fenêtre Settings s’ouvre sur les catégories et le contenu du projet. Sur le symbole JavaScript pLimit, Refactor This a proposé le renommage, la conversion en export nommé et le déplacement vers un nouveau fichier. Les captures portent sur le thème Islands Dark. Les fenêtres JavaScript spécialisées, la configuration complète Run/Debug et la comparaison géométrique de toutes les surfaces restent ouvertes.

## Écart avec les IDE de référence

| Domaine | Briques héritées ou livrées | Travail restant |
| --- | --- | --- |
| Navigation | Search Everywhere avec portées fichiers, classes, symboles et actions, historique des fichiers récents, arborescence, définitions, usages | Résultats de contenu, classement, validation du double Maj sur clavier physique après le test automatisé GPUI |
| Édition intelligente | vtsls, ESLint, Prettier, renommage LSP, corrections et notifications de déplacement de fichiers | Aperçu et annulation cohérente des changements multi-fichiers, couverture des extractions et déplacements, comparaison sur des cas réels |
| Tests Web | Détection Jest et Vitest, lancement par package, fichier ou test, adaptateurs Node et Chrome | Arbre de résultats structuré, relance ciblée, piles cliquables, Playwright et résolution des runners dans un monorepo |
| Java | Extension Zed Java, JDT LS et adaptateur Java Debug | Import et navigation Maven/Gradle multi-module, résultats JUnit, points d’arrêt et diagnostic des versions JDK |
| Extensions | Runtime Wasm et catalogue Zed | Matrice canal × version WIT, installation/mise à jour/désactivation sur profil vierge, tests de grammaire, serveur et adaptateur |
| Prise en main | Lanceur macOS, réglages, panneaux et raccourcis | Import sélectif des préférences et configurations, raccourcis documentés, validation Linux/Windows |

Le [projet de vérification Node](tooling/jzedi-smoke/README.md) couvre la recherche, la navigation et la relance d’une tâche. Les tests d’acceptation utilisent un monorepo TypeScript avec un frontend React, une bibliothèque partagée et des cas Vitest réussis et échoués. Deux projets JVM de deux modules, l’un Maven et l’autre Gradle, valident le renommage, JUnit et les points d’arrêt. Pour chaque projet, tester aussi la réouverture et la persistance des réglages.

## Architecture

- **Jzedi** assemble l’interface GPUI, le profil de raccourcis, la navigation et les commandes de projet. Le nom, les thèmes et le lanceur font partie du fork.
- **Zed** fournit l’éditeur, les projets, Git, le terminal, les tâches, les clients LSP/DAP et l’hôte d’extensions. Les mises à niveau du fork doivent vérifier l’installation d’une extension, le chargement de sa grammaire et le lancement de son serveur de langage.
- **Java et extensions IntelliJ** avancent séparément. Java démarre avec JDT LS et son adaptateur de debug. Les actions IntelliJ passent par la JVM de PotPourri à la demande. Les fenêtres peuvent partager un processus. Mesurer séparément le coût des actions, des fenêtres et du serveur de langage. La compatibilité se publie par extension et par capacité. Une fenêtre Swing, une action ou un refactoring exigent chacun une intégration spécifique.

## Répartition initiale

- Interface et intégration du fork, identité Jzedi, réglages, construction et installation macOS.
- Navigation, recherche et raccourcis.
- Tâches, configurations et commandes de débogage.
- Audit JS/TS, Java, refactorings, tests et compatibilité des extensions.

Les références fonctionnelles viennent des [fonctionnalités WebStorm](https://www.jetbrains.com/webstorm/features/), de la [documentation du debugger Zed](https://zed.dev/docs/debugger) et du [SDK de plugins IntelliJ](https://plugins.jetbrains.com/docs/intellij/plugin-extensions.html).
