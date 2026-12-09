# Tester la passerelle IntelliJ

Ouvrir un fichier TypeScript et choisir **Tools → Preview IntelliJ File Outline**. Java 17 ou supérieur doit être disponible. Pour compiler la passerelle depuis les sources, placer les outils javac et jar du JDK dans le PATH avant la compilation.

Ouvrir un fichier et sélectionner du texte. Choisir **Settings → Plugins → Choose Plugin…** ou **Tools → Run IntelliJ Action…** et sélectionner le ZIP original ou un JAR autonome (32 Mio maximum). Pour les ZIP, Jzedi lit jusqu’à 128 bibliothèques dans lib, pour un total de 64 Mio décompressés et un descripteur META-INF/plugin.xml unique. La sélection du paquet est à refaire à chaque invocation.

- **Native** exécute une commande Rust sans JVM. Avec [String Manipulation 9.16.0](https://plugins.jetbrains.com/plugin/2162-stringmanipulation/versions/stable/820000), sélectionner un identifiant, chercher « native snake » puis valider. Annuler avec ⌘Z. Les neuf correspondances utilisent les conventions de conversion de Jzedi qui peuvent différer de celles du plugin.
- **Java · Experimental** indique une déclaration détectée, sans garantie de compatibilité. Java est bloqué dans les projets restreints et distants. Dans un projet local de confiance, confirmer seulement si le code est fiable. Il s’exécute avec les droits du compte, sans bac à sable, et reçoit les modifications non enregistrées. Les limites de mémoire et de durée ne protègent pas des actions malveillantes.

## Périmètre

Le [plugin de démonstration](https://github.com/bastiencantet/PotPourri/blob/v0.1.0/demo/FileOutline.java) est compilé contre les classes de compatibilité de Jzedi. La compatibilité binaire avec un plugin tiers doit être évaluée séparément. Les contrats de référence sont ceux des [actions](https://plugins.jetbrains.com/docs/intellij/action-system.html), des [fichiers PSI](https://plugins.jetbrains.com/docs/intellij/psi-files.html) et de [DialogWrapper](https://plugins.jetbrains.com/docs/intellij/dialog-wrapper.html).

- Jzedi transmet le texte, le curseur et l’arbre syntaxique principal en positions UTF-16. Limites de 1 Mio de texte et 50 000 nœuds. Les types des nœuds proviennent de Tree-sitter. Les espaces peuvent être absents. Aucune résolution des références du projet ni modification PSI.
- Swing construit en mémoire un résultat en lecture seule. GPUI présente les libellés, listes, séparateurs et zones de texte après la fin de Java. Les boutons interactifs et le dessin personnalisé restent à implémenter.
- Une action à la fois, délai de 10 secondes. Le tas est plafonné à 48 Mio. La mémoire totale inclut aussi le code compilé, les piles et les allocations natives. Une action volumineuse peut échouer.

## Mesure sur macOS Apple Silicon

Avec Java 21, exécuter depuis la racine du dépôt PotPourri les commandes suivantes en adaptant le chemin de sortie Cargo si nécessaire.

```sh
cargo test --locked -p potpourri --lib -- --include-ignored --skip local_plugin
script/benchmark-intellij-bridge target/debug/build/potpourri-*/out
```

Dix lancements par configuration en ordre alterné, 20 000 nœuds synthétiques et résultat identique octet par octet. Le pic RSS médian mesuré par /usr/bin/time -l pour le seul processus Java passe de 65,55 à 56,56 Mio (−13,7 %). Durée médiane de 594 à 584 ms. Le coût du processus Rust et des autres plugins est exclu. La passerelle ne conserve aucune JVM entre les actions.
