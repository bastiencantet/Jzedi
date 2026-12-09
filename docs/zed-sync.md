# Mettre à jour Zed dans Jzedi

Jzedi embarque Zed dans son exécutable. La commande **Check for Updates** installe une version de Jzedi déjà compilée. Elle ne remplace jamais le moteur par l’application Zed officielle. Les versions du produit et de son moteur se trouvent respectivement dans `JZEDI_VERSION` et `ZED_UPSTREAM.json`.

## Surveillance

Le [workflow de synchronisation](https://github.com/bastiencantet/Jzedi/actions/workflows/jzedi-sync-zed.yml) contrôle la dernière version stable chaque jour à 05 h 27 UTC. On peut le déclencher manuellement depuis la branche `jzedi/main`. Le rapport JSON distingue les états suivants.

- `current` indique que le moteur est déjà à jour.
- `conflicts` fournit les fichiers à traiter. Aucune branche distante contenant des marqueurs de conflit n’est publiée.
- `ready` indique une fusion textuelle propre. Le workflow crée une branche de revue `sync/zed-vX.Y.Z` si elle n’existe pas et lance les contrôles macOS. Il ne remplace jamais une branche existante.

La validation de la branche candidate ne dispose que de droits de lecture. Elle vérifie la compilation, les tests de mise à jour et la version du binaire. Les branches de résolution poussées manuellement sous le même préfixe bénéficient des mêmes contrôles. Aucune fusion vers la branche principale ni diffusion aux utilisateurs ne se fait sans validation humaine.

## Préparer une mise à jour locale

Utiliser Git 2.45 ou supérieur, Python 3 et curl. Les commandes suivantes partent du dernier commit public de Jzedi. Les fichiers locaux, y compris ceux de l’index, sont ignorés. Pour tester une modification locale, la committer sur une branche puis préciser `--source HEAD`.

```sh
git fetch origin jzedi/main
script/test-sync-zed
script/sync-zed --source origin/jzedi/main
script/sync-zed --source origin/jzedi/main --tag v1.32.0 --prepare ../Jzedi-zed-1.32.0
```

Sans `--prepare`, la commande n’écrit aucun fichier dans la copie de travail. Elle met en cache les deux instantanés officiels sous `refs/jzedi/zed/` et utilise le SHA épinglé comme base explicite pour Git. Cela permet de travailler sans télécharger l’historique complet. Ajouter `--offline --tag v1.32.0` pour rejouer la comparaison depuis le cache. Un code de sortie 2 accompagne un rapport de conflits, un échec technique renvoie 1. Une destination existante n’est jamais réutilisée.

Avec `--prepare`, Git crée un worktree et une branche à partir du commit demandé. Le dossier `.github` du fork reste intact afin de ne pas réactiver les pipelines de Zed. Les conflits disposent des trois versions de l’index pour les outils de fusion. Le nouveau fichier de version est préparé **uniquement dans la branche candidate**. Il n’atteste pas que cette version compile.

## Valider et livrer

Dans le worktree candidat, examiner `git status` et `git diff --name-only --diff-filter=U`. Résoudre chaque conflit, puis indexer les fichiers choisis. Préserver le nom du binaire, les canaux de mise à jour, les chemins de profil et les dépendances PotPourri. La fusion porte sur des instantanés, donc utiliser un commit normal une fois les conflits résolus.

```sh
git diff --cached --check
git diff --cached --exit-code -- .github
cargo check --locked -p zed --bin jzedi
cargo test --locked -p auto_update --lib jzedi::
cargo build --locked -p zed --bin jzedi
target/debug/jzedi --version
```

Tester aussi la recherche par double Maj, les diffs Git, les worktrees et les extensions dans un profil temporaire. Faire relire la branche avant fusion. Une version publique nécessite ensuite sa propre augmentation de version, la construction du paquet macOS et la vérification de son empreinte.

## Limiter les écarts

Les menus spécifiques sont dans `crates/zed/src/zed/jzedi_menus.rs`. Conserver `app_menus.rs` identique au fichier de la version amont. Les autres points à isoler en priorité sont les vues de diff et les adaptations des composants GPUI.
