# Docker et Kubernetes dans Jzedi

Ouvrir **Tools → Plugin Marketplace → Tested**, puis **Install → Open** sur Docker ou Kubernetes. L’installation active une intégration native de Jzedi. Aucun JAR JetBrains ni outil système n’est installé. Les commandes **Open Docker** et **Open Kubernetes** permettent de revenir au panneau depuis la palette. **Uninstall** désactive l’intégration sans toucher aux ressources.

Les outils sont exécutés sur la machine qui fait tourner Jzedi, y compris si le projet est distant. Utiliser uniquement des contextes de confiance. La configuration de kubectl peut lancer un programme d’authentification.

| Outil requis | Ressources en lecture seule |
| --- | --- |
| Docker CLI et moteur accessible | Conteneurs, images, volumes, réseaux |
| kubectl et cluster accessible | Pods, déploiements, services, StatefulSets du namespace actif |

Le panneau conserve le contexte sélectionné à son ouverture. Après un changement dans le terminal, fermer et rouvrir le panneau. **Refresh** recharge la vue. **Logs** demande les 100 dernières lignes par conteneur. Cliquer sur **Pods** ou **Containers** pour revenir. Les logs peuvent contenir des données confidentielles. Les réponses sont limitées à 1 Mio par flux. Les opérations d’écriture, le débogage et l’assistance à l’édition des manifestes ne sont pas inclus.

## Vérification

Depuis la racine du dépôt, lancer `script/test-jzedi-kubernetes` avec Python 3.9+, rustc compatible avec l’édition 2024 et kubectl. Le test utilise un serveur local temporaire et un kubeconfig isolé. Le test Rust ignoré `local_contexts` interroge les deux contextes réels sur demande.
