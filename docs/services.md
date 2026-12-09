# Docker et Kubernetes dans Jzedi

Ouvrir **Tools → Plugin Marketplace → Tested**, puis **Install → Open** sur Docker (native) ou Kubernetes (native). Les [menus des archives officielles](plugin-menus.md) sont indépendants. L’installation active une intégration native de Jzedi. Aucun JAR JetBrains ni outil système n’est installé. Les commandes **Open Docker** et **Open Kubernetes** permettent de revenir au panneau depuis la palette. **Uninstall** désactive l’intégration sans toucher aux ressources.

Les outils sont exécutés sur la machine qui fait tourner Jzedi. Utiliser uniquement des contextes de confiance. La configuration de kubectl peut lancer un programme d’authentification.

## Docker

Le client Docker doit pouvoir joindre son moteur. **Containers** permet de consulter les logs, de démarrer, d’arrêter ou de redémarrer un conteneur après confirmation du contexte et de l’identifiant. Vérifier la cible, notamment si Docker pointe vers un moteur distant. Après un délai dépassé, vérifier l’état avec **Refresh** avant de réessayer. Les vues **Images**, **Volumes**, **Networks** et **Compose** sont en lecture seule. La dernière nécessite Docker Compose v2.

## Kubernetes

Le panneau commence sur le contexte et le namespace actifs de kubectl. Choisir **Contexts → Use** pour basculer le panneau sur un autre contexte, dans le namespace `default`. Utiliser ensuite **Namespaces → Use** pour sélectionner le namespace voulu. Ces choix restent locaux au panneau. Le kubeconfig est inchangé. Les droits du compte peuvent limiter la liste des namespaces.

Les vues disponibles couvrent les pods, déploiements, services et StatefulSets. Dans **Pods**, saisir par exemple `8080:80` et cliquer sur **Forward** sur la ligne voulue. Le terminal ouvre le port local 8080 sur `127.0.0.1` vers le port 80 du pod. Arrêter la redirection avec Ctrl+C dans ce terminal.

## Terminal et logs

**Shell** ouvre `sh` dans le conteneur ou le conteneur par défaut du pod. L’image doit fournir ce shell. Le terminal et la redirection nécessitent un projet local de confiance et les outils accessibles dans le PATH du terminal. Les noms de contextes contenant des caractères autres que lettres ASCII, chiffres, point, tiret ou soulignement sont refusés pour ces actions.

**Refresh** recharge la vue. **Logs** demande les 100 dernières lignes par conteneur. Cliquer sur **Pods** ou **Containers** pour revenir. Les logs peuvent contenir des données confidentielles. Les réponses sont limitées à 1 Mio par flux.

## Compatibilité et tests

[Le rapport des modules](service-modules.json) recense les identifiants extraits des deux modules ciblés par l’exemple `inspect_services` de PotPourri. Pour le régénérer depuis PotPourri, exécuter `cargo run --locked --example inspect_services -- docker.zip kubernetes.zip` avec les archives correspondantes. Il s’agit d’un inventaire statique. Jzedi implémente les commandes ci-dessus avec les clients locaux. Les classes des plugins officiels et leurs interfaces IntelliJ ne sont pas exécutées. Le module Kubernetes déclare notamment une dépendance à IntelliJ Ultimate. Aucune JVM n’est lancée par ces panneaux.

Depuis la racine de Jzedi, lancer `script/test-jzedi-docker` et `script/test-jzedi-kubernetes` avec Python 3.9+, rustc compatible avec l’édition 2024 et les clients correspondants. Les tests utilisent des serveurs simulés sur la boucle locale et des configurations temporaires. Le test Rust ignoré `local_contexts` interroge les contextes réels sur demande.
