# Jzedi — du build 67 à la bêta publique

**Décision du 28 décembre 2026 — ouvrir un pilote Mac après validation du prochain binaire. Garder la campagne publique pour la sortie du pilote.**

**Jzedi est un IDE modulaire pour plusieurs écosystèmes.** Un seul éditeur, un seul projet et plusieurs modules actifs à la fois. Un monorepo peut combiner un frontend Web, un service JVM, une bibliothèque Rust et une base SQL. Le Web est le premier parcours à finaliser. Les extensions Zed restent disponibles indépendamment du choix des modules. Le pont IntelliJ reste expérimental.

[Version distribuée](https://github.com/bastiencantet/Jzedi/releases/tag/v0.1.33) · [Historique jusqu’au 13 décembre](ROADMAP-HISTORY.md) · [Validation par lots](docs/batched-validation.md) · [Limites de PotPourri](docs/intellij-bridge.md)

## Ce qui est vérifié

| Sujet | Preuve | Ce qui manque |
| --- | --- | --- |
| Distribution | Dépôt public. Les sources du build 64 pointent sur `5b5d1f0b09`. Le 27 décembre, le ZIP arm64 de 225 905 159 octets correspond au SHA-256 publié. | Le build 65 est signé ad hoc. Le candidat destiné au grand public doit être signé Developer ID, notarié et essayé sur un autre Mac. |
| Interface | Le correctif du 24 décembre est inclus dans le build 65. Sur WebStorm 2025.3.1.1, le bouton Projet mesuré fait 24 × 24 pt sur une barre de 35 pt. Le pas visé est de 32 pt. | La comparaison initiale utilisait Jzedi 0.1.29. Les deux barres du binaire de test mesurent 35 pt en clair et sombre. Vérifier encore les états de survol, les petits écrans et le paquet de distribution. |
| Plugins | Sur 100 profils figés, 91 préparés, 88 avec des signatures à vérifier, trois sans demande. Les 17 conflits de modules ont disparu. | Neuf archives dépassent les limites. Il reste 41 185 symboles à vérifier. Les sondes de signatures n’exécutent pas les fonctionnalités. |
| Retours | Formulaires locaux prévus pour bogues, plantages et suggestions. | Issues et Discussions désactivées lors du contrôle. Tester le canal choisi depuis un autre compte avant tout appel à retours. |

## 0. P0 — socle multi-IDE et modules

Le [registre Rust](crates/zed/src/zed/jzedi_modules/catalog.rs) déclare les identifiants, les fichiers indicateurs et les commandes de chaque module. Le [panneau](crates/zed/src/zed/jzedi_modules.rs) est accessible dans **Tools → IDE Modules…**. Ce panneau est inclus à partir du build 65.

| Module | Premier périmètre | État du module Jzedi |
| --- | --- | --- |
| IDE Core | Éditeur, recherche, Git, terminal, extensions, confiance, mises à jour | Toujours disponible |
| Web | TypeScript, JavaScript, HTML, CSS, Node, frameworks, Vitest | Commandes branchées, parcours complet à valider |
| JVM | Java, Kotlin, Gradle et Maven | Prévu |
| Python | Environnements, tests et débogage | Prévu |
| Rust | Cargo, rust-analyzer et débogage natif | Prévu |
| Go | Modules, tests et Delve | Prévu |
| PHP | Composer, PHPUnit et Xdebug | Prévu |
| Ruby | Bundler, Rails et tests | Prévu |
| C / C++ | CMake, compilation et LLDB | Prévu |
| .NET | Solutions, MSBuild et tests | Prévu |
| Mobile | Android, Apple et Flutter | Prévu |
| Data & SQL | Sources de données, requêtes et notebooks | Prévu |
| Cloud & DevOps | Conteneurs, Kubernetes et infrastructure | Prévu |

« Prévu » décrit le regroupement des outils dans Jzedi. Les fonctions déjà fournies par Zed, ses extensions ou PotPourri restent indépendantes.

- [x] Déclarer les modules, identifier les marqueurs à la racine des dossiers ouverts et isoler les préférences par espace de travail. Ne rien installer lors de la détection.
- [x] Distinguer les commandes opérationnelles des emplacements réservés. Le sélecteur Auto / On / Off agit sur les raccourcis du panneau.
- [x] Enregistrer les préférences des projets locaux selon leurs dossiers ouverts. Le même ensemble de dossiers retrouve ses choix après redémarrage, même si la base attribue un nouvel identifiant à la fenêtre. Les worktrees restent distincts.
- [x] Repérer les fichiers de projet à la racine, au premier niveau et dans les sous-projets de `apps`, `packages`, `modules`, `projects` et `services`. Afficher et ouvrir le fichier détecté. Limiter le parcours de l’index par racine à 4 096 entrées et à 128 dossiers en attente.
- [x] Rejouer six lancements sur un profil jetable macOS. Vérifier le choix automatique de Web, sa désactivation persistante, le retour persistant à Auto et l’ouverture de `apps/site/package.json`. [Protocole](docs/batched-validation.md#panneau-des-modules-sur-macos).
- [ ] Vérifier les changements à chaud du projet, les très grands monorepos et les changements de dossier racine dans une fenêtre déjà ouverte.
- [ ] Déclarer les contributions aux menus, panneaux, tâches, LSP et DAP par capacité. Gérer les dépendances, les cycles et les conflits. Partager les services et arrêter un processus uniquement après libération par le dernier module utilisateur.
- [ ] Valider un projet mixte et deux fenêtres indépendantes. La fermeture d’un module doit préserver les outils partagés, les extensions installées, les fichiers non enregistrés et les choix des autres projets.

## 1. P0 — Web et qualité du socle commun

**Contrôles locaux du 27 décembre.** Le contrôle Cargo de la cible Jzedi et les trois tests initiaux du registre passent. Avec Vitest 3.2.4, les 24 scénarios du pilote de tests passent, dont la sélection d’un seul test et la relance d’une suite. Les sondes DAP TypeScript et React TSX atteignent le point d’arrêt dans chacun des deux worktrees. Le rapport de relance exclut maintenant les voisins non sélectionnés. Le test du script de création du paquet Mac passe avec un exécutable de démonstration. La validation graphique et l’installation du futur binaire restent ouvertes.

Chaque case reste ouverte jusqu’à obtention d’une preuve associée au même candidat. Les numéros de version seront choisis au moment de la livraison.

- [ ] **Intégration.** Examiner les changements locaux, inclure les SVG et sources Java non suivis, comparer la copie de PotPourri avec la version retenue. Figer les révisions Jzedi, Zed et PotPourri. Reproduire le build depuis un clone propre.
- [x] **Git Log, build 67.** Historique en bas à gauche, graphe, branches, fichiers et filtres. Actions Git avec confirmation pour les dépôts locaux de confiance.
- [ ] **Git Log avancé.** Sélection multiple, rebase interactif et validation complète des menus au clavier.
- [x] **Canaux de mise à jour, build 66.** Stable par défaut. Beta inclut les préversions. Le retour au canal stable conserve la version installée jusqu’à une version supérieure.
- [x] **Import local au premier démarrage, build 66.** Proposer les profils compatibles détectés sur le Mac. Permettre de choisir les réglages à reprendre ou de passer cette étape. Rouvrir le sélecteur via **Tools → Import IDE Profile…**. [Périmètre et vérification](docs/batched-validation.md#import-de-profil-au-premier-démarrage).
- [ ] **Premier lancement.** Installer depuis le ZIP sur un compte macOS vierge. Ouvrir un projet sans Java ni connexion à un fournisseur IA. Vérifier les demandes de consentement, le fonctionnement hors ligne et la séparation des préférences Zed et Jzedi.
- [ ] **Parcours TypeScript.** Essayer un dépôt Vite et un monorepo pnpm. Ouvrir par double Maj, naviguer entre déclaration et usages, renommer entre fichiers, annuler, formater, lire les diagnostics ESLint, lancer Vitest, s’arrêter à un point d’arrêt et relancer un test individuel. Vérifier le diff final sur disque.
- [ ] **Git.** Ouvrir deux worktrees du même dépôt. Vérifier le chemin du terminal, la branche, les changements et le dernier projet rouvert. Tester diff côte à côte, sélection partielle, conflit, annulation et commit. Contrôler que l’autre worktree reste intact.
- [ ] **Interface.** Comparer Projet, Structure, Recherche, Terminal, Git, Services et débogage en clair et sombre sur la même échelle Retina. Mesurer les barres, rayons, séparations, polices, menus, survols et sélection clavier. Vérifier les boutons à petite largeur et avec VoiceOver. Archiver les captures avant et après.
- [ ] **Extensions.** Installer, mettre à jour, désactiver puis supprimer une extension Zed. Tester aussi le refus d’une installation IntelliJ et la récupération après arrêt du processus Java. Aucun téléchargement de runtime Java à l’ouverture d’un projet ordinaire.
- [ ] **Mesures.** Sur le même Mac et le même projet, comparer le build 64 et le candidat. Faire cinq lancements à froid et dix à chaud. Noter la médiane avant première saisie, le pic mémoire et la mémoire au repos après cinq minutes. Refaire avec Services ouvert en comptant Jzedi et la JVM. Examiner toute hausse supérieure à 10 % avant promotion.

**Règle de compilation.** Un coordinateur lance la [batterie groupée](docs/batched-validation.md), puis prépare l’application une fois. Les essais suivants réutilisent le binaire et son empreinte. Les scripts de capture, de test et de mesure sont dans `script/`. Un résultat sur un ancien binaire ne valide pas le candidat.

## 2. P0 — Distribution — avant invitation des testeurs

- [ ] Séparer les paquets de développement et de distribution. Signer le lanceur, le cœur et l’application. Vérifier la notarisation, le ticket agrafé et l’ouverture depuis un téléchargement navigateur. N’imposer aucun contournement de Gatekeeper.
- [ ] Tester le passage 64 → candidat dans un profil jetable, puis une interruption réseau, un ZIP altéré et une reprise. Vérifier le lien vers les notes Jzedi, la conservation des réglages et la réouverture du bon worktree. Documenter et répéter le retour au build précédent.
- [ ] Vérifier les licences et mentions de chaque icône, police, dépendance et runtime distribué. Distinguer les ressources de comparaison des ressources livrées. Publier les sources correspondant au paquet.
- [ ] Décrire en une page ce qui sort du Mac, les options de mise à jour et de télémétrie, les permissions des extensions et la suppression du profil. Vérifier ces affirmations sur un profil neuf.
- [ ] Ouvrir un canal de support Jzedi, publier les formulaires, tester le dépôt d’un ticket expurgé et indiquer un canal privé distinct pour les signalements sensibles.

## 3. Pilote — une semaine de travail réelle

Seuils proposés pour décider de la campagne, à valider avant les invitations. Recueillir les retours avec consentement. Un abandon compte dans le dénominateur.

| Épreuve | Seuil proposé |
| --- | --- |
| 10 développeurs Mac, dont au moins 5 utilisateurs quotidiens de WebStorm | Au moins 9 installent et ouvrent leur dépôt sans assistance |
| Première session | Au moins 8 terminent recherche, édition, test et revue du diff sans changer d’éditeur |
| Usage répété | Au moins 6 utilisent Jzedi trois jours distincts sur leur propre projet |
| Fiabilité | Zéro incident ouvert de perte de données, écriture dans le mauvais dépôt, accès non sollicité, installation bloquée ou crash reproductible du parcours principal |

Demander à chaque participant quel geste lui a fait rouvrir son ancien IDE. Corriger les trois motifs les plus fréquents, puis refaire le parcours avec les personnes concernées. En cas d’échec, prolonger le pilote et conserver le dernier paquet fiable.

## 4. Lancement public — montrer une preuve en 45 secondes

| Temps | Capture réelle du candidat |
| --- | --- |
| 0–8 s | Ouvrir un projet public de démonstration et retrouver un test rouge par double Maj. |
| 8–22 s | Naviguer jusqu’à la fonction, la renommer et corriger le cas limite. |
| 22–34 s | Relancer Vitest, montrer le résultat vert puis ouvrir Changes. |
| 34–45 s | Examiner le diff partagé, sélectionner le bon changement et montrer le commit. |

- [ ] Livrer le dépôt de démonstration avec un état initial reproductible. Enregistrer sans accélération, sans données personnelles et avec les touches visibles.
- [ ] Remplacer dans le README la capture 0.1.7 par le rendu du candidat. Mettre la vidéo, le téléchargement Mac Apple Silicon, les prérequis, les limites et le lien de retour au premier écran. Distinguer clairement les extensions Zed des expériences IntelliJ.
- [ ] Préparer une annonce technique pour GitHub et Show HN, puis une courte vidéo pour les communautés TypeScript. Publier les configurations et mesures brutes de toute comparaison de performance. Ne revendiquer ni parité totale avec WebStorm ni compatibilité avec 91 % des plugins.
- [ ] À J+1, examiner les échecs d’installation et les incidents bloquants. À J+7, publier les correctifs, les limites connues et les trois prochaines priorités. Suspendre la promotion si une régression critique apparaît.

## 5. Après la bêta — deux chantiers indépendants

**Modules métier.** Poursuivre les P0 Web jusqu’à validation, puis ouvrir les autres modules selon les usages du pilote. Pour chacun, exiger un projet exemple, navigation, édition, exécution, test et débogage quand ils s’appliquent, ainsi qu’un essai de coexistence avec Web. Rejouer ces parcours sur une mise à jour de Zed avant intégration.

**PotPourri.** Traiter les grosses extensions par lecture sélective et budgets mesurés. Rejouer les 100 profils à corpus constant. Pour chaque plugin, publier séparément les résultats d’installation, de résolution des signatures, d’ouverture et d’exécution d’une action réelle. Docker conserve 560 références à vérifier et Kubernetes 508. Valider sur des environnements jetables la découverte des services, la sélection, les logs, le rafraîchissement, la déconnexion et la libération mémoire. Le chargement des classes seul ne suffit pas.
