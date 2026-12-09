# Compatibilité Marketplace — Jzedi 0.1.14

## Nouvel essai avec Jzedi 0.1.15

Les résultats du tableau ci-dessous restent ceux de 0.1.14. Avec les ZIP complets, le nouveau sélecteur détecte 128 entrées distinctes pour String Manipulation 9.16.0, 26 pour GitToolBox 600.3.9 et 80 pour Material Theme UI 14.3.1. Neuf commandes de String Manipulation utilisent l’éditeur Rust. La conversion en snake_case et son annulation ont été vérifiées dans l’application. Aucun bytecode de ces trois plugins n’a été exécuté. L’importeur de thèmes charge 32 variantes statiques de Material Theme UI et ignore les variantes sans couleurs reconnues. Les imports One Dark, Gruvbox et Dark Purple passent aussi.

## Relevé historique

Relevé du 9 décembre 2026. [Classement WebStorm par téléchargements](https://plugins.jetbrains.com/api/searchPlugins?products=WebStorm&orderBy=downloads&max=20). Les téléchargements sont cumulés sur le Marketplace, toutes installations confondues. Le filtre sélectionne les produits compatibles. Le dernier paquet publié par plugin peut viser une autre version de l’IDE.

L’outil Rust a lu le JAR contenant META-INF/plugin.xml de chaque paquet examiné, sans exécuter le code tiers. Une action détectée peut encore échouer à cause de sa classe parente, des méthodes appelées ou de dépendances absentes. Le chargeur actuel ignore les descripteurs secondaires et les bibliothèques voisines. Un zéro concerne uniquement les actions que ce chargeur découvre. Les paquets de plus de 32 Mo ont été laissés de côté pour cette analyse.

| Rang | Plugin | Téléchargements | Version examinée | JAR du paquet | Actions détectées |
|---:|---|---:|---|---:|---:|
| 1 | [JetBrains AI Assistant](https://plugins.jetbrains.com/plugin/22282-jetbrains-ai-assistant) | 274 371 110 | — | — | Non testé |
| 2 | [GitHub Copilot - Your AI Pair Programmer](https://plugins.jetbrains.com/plugin/17718-github-copilot--your-ai-pair-programmer) | 58 570 049 | — | — | Non testé |
| 3 | [Subversion](https://plugins.jetbrains.com/plugin/11553-subversion) | 55 855 783 | [263.8311.220](https://plugins.jetbrains.com/plugin/11553-subversion/versions/stable/1234185) | 2 | 21 |
| 4 | [JetBrains IDE Services](https://plugins.jetbrains.com/plugin/17356-jetbrains-ide-services) | 44 358 119 | [2026.1.6.149-ij263](https://plugins.jetbrains.com/plugin/17356-jetbrains-ide-services/versions/stable/1228109) | 17 | 2 |
| 5 | [Qoder CN (Formerly Lingma) - Alibaba Cloud AI Coding Assistant](https://plugins.jetbrains.com/plugin/17809-qoder-cn-formerly-lingma--alibaba-cloud-ai-coding-assistant) | 43 466 722 | — | — | Non testé |
| 6 | [Chinese (Simplified) Language Pack / 中文语言包](https://plugins.jetbrains.com/plugin/13710-chinese-simplified-language-pack----) | 40 438 490 | [232.322](https://plugins.jetbrains.com/plugin/13710-chinese-simplified-language-pack----/versions/stable/575323) | 1 | 0 |
| 7 | [Junie, the AI coding agent by JetBrains](https://plugins.jetbrains.com/plugin/26104-junie-the-ai-coding-agent-by-jetbrains) | 39 618 961 | [263.2144.30](https://plugins.jetbrains.com/plugin/26104-junie-the-ai-coding-agent-by-jetbrains/versions/stable/1223531) | 29 | 0 |
| 8 | [Kotlin](https://plugins.jetbrains.com/plugin/6954-kotlin) | 38 296 348 | — | — | Non testé |
| 9 | [Docker](https://plugins.jetbrains.com/plugin/7724-docker) | 34 661 432 | [262.13037.25](https://plugins.jetbrains.com/plugin/7724-docker/versions/stable/1231788) | 12 | 0 |
| 10 | [.env files](https://plugins.jetbrains.com/plugin/9525--env-files) | 34 596 904 | [263.8311.214](https://plugins.jetbrains.com/plugin/9525--env-files/versions/stable/1233876) | 1 | 0 |
| 11 | [Dart](https://plugins.jetbrains.com/plugin/6351-dart) | 29 599 905 | [512.0.0](https://plugins.jetbrains.com/plugin/6351-dart/versions/stable/1234456) | 2 | 20 |
| 12 | [GitHub](https://plugins.jetbrains.com/plugin/13115-github) | 29 303 706 | [263.8311.30](https://plugins.jetbrains.com/plugin/13115-github/versions/stable/1224622) | 8 | 0 |
| 13 | [GitLab](https://plugins.jetbrains.com/plugin/22857-gitlab) | 28 495 746 | [263.8311.30](https://plugins.jetbrains.com/plugin/22857-gitlab/versions/stable/1224738) | 11 | 0 |
| 14 | [Flutter](https://plugins.jetbrains.com/plugin/9212-flutter) | 25 922 752 | [99.0.0](https://plugins.jetbrains.com/plugin/9212-flutter/versions/stable/1234459) | 4 | 32 |
| 15 | [Rainbow Brackets](https://plugins.jetbrains.com/plugin/10080-rainbow-brackets) | 25 397 241 | [2026.2.3](https://plugins.jetbrains.com/plugin/10080-rainbow-brackets/versions/stable/1221798) | 2 | 0 |
| 16 | [Full Line Code Completion](https://plugins.jetbrains.com/plugin/14823-full-line-code-completion) | 24 680 789 | — | — | Non testé |
| 17 | [Vue.js](https://plugins.jetbrains.com/plugin/9442-vue-js) | 23 909 318 | [263.8311.189](https://plugins.jetbrains.com/plugin/9442-vue-js/versions/stable/1232236) | 10 | 0 |
| 18 | [Space](https://plugins.jetbrains.com/plugin/13362-space) | 23 351 957 | [263.7307.200](https://plugins.jetbrains.com/plugin/13362-space/versions/stable/1212221) | 4 | 2 |
| 19 | [Package Checker](https://plugins.jetbrains.com/plugin/18337-package-checker) | 23 237 569 | [263.8311.100](https://plugins.jetbrains.com/plugin/18337-package-checker/versions/stable/1228811) | 3 | 5 |
| 20 | [IdeaVim](https://plugins.jetbrains.com/plugin/164-ideavim) | 22 749 603 | [2.49.1](https://plugins.jetbrains.com/plugin/164-ideavim/versions/stable/1225302) | 20 | 0 |
| Hors top 20 | [GitToolBox](https://plugins.jetbrains.com/plugin/7499) |  | [600.3.9+263](https://plugins.jetbrains.com/plugin/7499-gittoolbox/versions/stable/1224697) | 24 | 0 |
| Hors top 20 | [StringManipulation](https://plugins.jetbrains.com/plugin/2162) |  | [9.16.0](https://plugins.jetbrains.com/plugin/2162-stringmanipulation/versions/stable/820000) | 10 | Limite dépassée |
| Hors top 20 | [.ignore](https://plugins.jetbrains.com/plugin/7495) |  | [4.5.7](https://plugins.jetbrains.com/plugin/7495--ignore/versions/stable/936603) | 2 | 3 |
| Hors top 20 | [Key Promoter X](https://plugins.jetbrains.com/plugin/9792) |  | [2026.1.2](https://plugins.jetbrains.com/plugin/9792-key-promoter-x/versions/stable/1098878) | 1 | 0 |
| Hors top 20 | [Atom Material Icons](https://plugins.jetbrains.com/plugin/10044) |  | [212.0.0](https://plugins.jetbrains.com/plugin/10044-atom-material-icons/versions/stable/1231803) | 13 | 0 |
| Hors top 20 | [Material Theme UI](https://plugins.jetbrains.com/plugin/8006) |  | [14.3.1](https://plugins.jetbrains.com/plugin/8006-material-theme-ui/versions/stable/1229476) | 10 | Limite dépassée |
| Hors top 20 | [One Dark Theme](https://plugins.jetbrains.com/plugin/11938) |  | [6.2.5](https://plugins.jetbrains.com/plugin/11938-one-dark-theme/versions/stable/1091393) | 1 | 0 |
| Hors top 20 | [Dark Purple Theme](https://plugins.jetbrains.com/plugin/12100) |  | [1.3](https://plugins.jetbrains.com/plugin/12100-dark-purple-theme/versions/stable/159154) | 1 | 0 |
| Hors top 20 | [Gruvbox Theme](https://plugins.jetbrains.com/plugin/12310) |  | [0.5.5](https://plugins.jetbrains.com/plugin/12310-gruvbox-theme/versions/stable/194775) | 2 | 0 |
| Hors top 20 | [Node.js](https://plugins.jetbrains.com/plugin/6098) |  | [263.7307.211](https://plugins.jetbrains.com/plugin/6098-node-js/versions/stable/1212873) | 2 | 2 |
| Hors top 20 | [Indent Rainbow](https://plugins.jetbrains.com/plugin/13308) |  | [2.2.0](https://plugins.jetbrains.com/plugin/13308-indent-rainbow/versions/stable/370912) | 2 | 1 |
| Hors top 20 | [Lombok](https://plugins.jetbrains.com/plugin/6317) |  | [263.8311.30](https://plugins.jetbrains.com/plugin/6317-lombok/versions/stable/1224753) | 3 | 0 |
| Hors top 20 | [Module Switch](https://plugins.jetbrains.com/plugin/11991) |  | [1.0](https://plugins.jetbrains.com/plugin/11991-module-switch/versions/stable/58422) | 1 | 1 |
| Hors top 20 | [Android Search It](https://plugins.jetbrains.com/plugin/17625) |  | [1.5](https://plugins.jetbrains.com/plugin/17625-android-search-it/versions/stable/140751) | 1 | 1 |

## Résultats pratiques

- L’importeur de thèmes a chargé One Dark (4 variantes), Gruvbox (6) et Dark Purple (1). Le test contrôle le fond et la couleur des mots-clés du premier thème de chaque paquet. Il ne valide pas toute l’apparence de l’IDE.
- Material Theme UI échoue sur Custom Theme (Material). Atom Material Icons requiert une prise en charge des icônes distincte de celle des thèmes.
- GitToolBox déclare 26 actions dans son descripteur. Le chargeur ne les retrouve pas dans le JAR principal. Ses intégrations de barre d’état, de complétion et d’annotations nécessitent aussi des services persistants.
- String Manipulation déclare 130 actions et dépasse la limite de 32. Pour les transformations de sélection, il faudrait exposer Editor et Document avec validation des modifications et annulation.
- .env files requiert notamment un index de fichiers, des références PSI et des inspections. Rainbow Brackets utilise des passes de coloration. Une JVM éphémère ne peut pas maintenir ces services entre deux actions.
- Pour réduire la mémoire, privilégier les réglages natifs vim_mode, colorize_brackets et git.inline_blame quand ils couvrent le besoin. Ils ne reproduisent pas toutes les fonctionnalités des plugins.

## Refaire les contrôles

Depuis le dépôt PotPourri, utiliser le JDK 17 ou supérieur pour construire la passerelle. Fournir le JAR principal extrait du paquet pour la détection et le paquet original pour les thèmes.

```sh
cargo run --locked -p potpourri --example inspect_actions -- plugin.jar
JZEDI_TEST_THEME=theme.zip cargo test --locked -p potpourri --lib local_plugin -- --ignored --nocapture
```
