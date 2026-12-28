# Validation de Jzedi par lots

## Cycle court de publication sur Mac

Le coordinateur attribue un parcours complet à chaque session. Un seul retour par lot suffit avec le correctif, les comportements modifiés, les filtres à lancer et les blocages. Les sessions peuvent écrire les tests de régression avec le code et vérifier localement les fichiers touchés. Elles laissent les compilations et les campagnes partagées au coordinateur.

Sur un dépôt propre avec la cible Cargo partagée configurée, cette commande prépare les harnais et lance les contrôles ciblés du bureau en un seul groupe.

```sh
script/test-jzedi-integration --potpourri ../PotPourri --jobs 2
```

Le mode `--service-tests` active les scénarios Services dans les harnais. Il évite de lier une application de prévisualisation et un exemple de recherche. Pour rejouer une sélection sur les mêmes révisions, utiliser `script/jzedi-batch --potpourri ../PotPourri --reuse --test extensions_ui:service_menu` avant la préparation de l’application. Si les exécutables sont stockés à part, fournir le même `--test-storage`. Le pilote refuse les résultats dont les sources ou les empreintes ont changé.

Après validation du lot, préparer une seule application ordinaire avec `--app`, puis utiliser `--prebuilt` pour fabriquer le ZIP à partir de cette application. Réserver la galerie complète et la campagne des 100 plugins aux vérifications de compatibilité planifiées. Les régressions directement liées aux changements restent à vérifier avant la publication.

Quand plusieurs sessions travaillent sur la même version, une seule session d’intégration compile. Les autres préparent leurs changements et leurs tests dans des copies de travail distinctes. Elles peuvent comparer les sources avec `javap`, vérifier les formats et rejouer des scénarios sur des binaires identifiés qui ne lancent aucun compilateur. Elles poursuivent le lot suivant sans attendre de nouveau binaire.

## Conserver le même ensemble de modules

Pour une validation de bureau, lancer une seule fois `script/test-jzedi-desktop --potpourri ../PotPourri --jobs 1` avec l’environnement Cargo ci-dessous. La commande groupe l’éditeur, les thèmes, les contrôles, Git, l’accueil, les réglages, le terminal, le débogueur, les extensions et l’application. Garder les mêmes modules entre deux lots permet à Cargo de réutiliser les bibliothèques construites avec les mêmes fonctionnalités de test.

Après préparation, sélectionner les scénarios nécessaires avec `script/jzedi-batch --potpourri ../PotPourri --reuse --test extensions_ui:service_menu`. La relecture ne lance aucune compilation. Si le volume de stockage séparé a été utilisé, indiquer également son chemin avec `--test-storage`.

## Préparer puis partager un lot

Dans sa fiche de lot, chaque session indique ses dépôts et révisions de départ et de fin, les fichiers concernés, les filtres de tests et les scénarios exacts, les contrôles déjà effectués et les vérifications en attente. Un résultat sur une ancienne version ne valide pas les nouveaux changements. Aucun script de construction ne lit ni n’exécute les commandes des fiches automatiquement.

Le coordinateur vérifie les conflits, regroupe les correctifs, confirme l’espace libre et l’absence d’autre compilation. Il garde le même chemin d’intégration, le même JDK, la même version de Rust et les mêmes profils Cargo. Il conserve le cache entre les lots. Le lancement suivant suppose un répertoire cible absolu, un cache Cargo préchargé et deux dépôts locaux propres. Remplacer les chemins par ceux de la machine.

```sh
export CARGO_TARGET_DIR=/path/to/shared-target
export CARGO_INCREMENTAL=0 CARGO_PROFILE_DEV_DEBUG=0 CARGO_PROFILE_TEST_DEBUG=0
script/jzedi-batch --potpourri ../PotPourri \
  --test ui:metrics_follow_the_ui_zoom \
  --test ui:workspace_surfaces_follow_ui_zoom \
  --test zed:test_double_shift_uses_default_binding_and_respects_user_keymap \
  --test zed:test_local_changelog_reuses_its_preview
```

Le script compare la copie embarquée de PotPourri, verrouille le dépôt Git commun et le répertoire cible, puis demande tous les exécutables de test à Cargo en une seule commande. Il sélectionne les cas par crate et signale les filtres sans correspondance. Les verrous sont coopératifs. Une commande Cargo lancée à la main ne consulte pas ces verrous.

Pour obtenir la fenêtre de contrôle visuel et les tests de l’IDE ensemble, ajouter `--preview` à la commande précédente. Le pilote utilise un seul appel à `cargo build --tests --bin jzedi` avec les crates sélectionnées. Cargo peut activer des fonctionnalités des dépendances de test dans cette version de l’application. La lancer avec un profil jetable via `--user-data-dir`, sans ouvrir de projet personnel. Le mode `--preview` requiert au moins un filtre de la crate `zed`.

Le fichier `$CARGO_TARGET_DIR/jzedi-batch.json` identifie les deux commits, les exécutables et les JAR avec leurs empreintes SHA-256. Il décrit les fichiers préparés. Le journal de test fait foi pour le résultat des scénarios. La clé `preview` désigne la prévisualisation locale, `test:zed` le harnais de tests et `app` l’application ordinaire.

Si le cache manque de place, ajouter `--test-storage /volume/externe/lot-04` à la préparation et à la relecture. Choisir un répertoire distinct par lot. Pour chaque nouvel exécutable de test, le pilote suspend son propre groupe de compilation, transfère le fichier, vérifie son empreinte SHA-256 puis reprend la compilation. Il conserve les fichiers qui existaient déjà dans le cache, les JAR et l’application à leur emplacement habituel. Utiliser `--reuse` pour rejouer le lot sans refaire l’édition de liens. Une collision de noms ou une copie incomplète laisse le fichier d’origine en place.

Pour économiser de la place, ajouter `--compress-tests` à `--test-storage`. Le pilote stocke les nouveaux exécutables de test au format gzip après avoir vérifié l’empreinte SHA-256 du contenu décompressé. Le volume de stockage doit prendre en charge les liens physiques. Un échec du transfert conserve le binaire d’origine. Lors du rejeu, `--reuse` vérifie les archives puis extrait uniquement le programme de test en cours sur le volume disposant du plus d’espace libre entre le cache Cargo et le stockage des tests. Prévoir la place pour le plus gros binaire décompressé. Le répertoire temporaire est libéré même en cas d’échec du test.

Après la préparation, le pilote exécute les groupes de tests indépendants même si l’un échoue. Il termine en erreur si une sélection est vide ou si un groupe échoue. Relancer les groupes concernés avec `--reuse` tant que les sources sont inchangées.

Si une compilation de prévisualisation échoue, le pilote peut encore tester les exécutables que Cargo a signalés comme produits pendant cette tentative. Le fichier porte alors la mention `incomplete`, le code de sortie de Cargo et la liste des sorties manquantes. La commande initiale reste en échec. La relecture accepte uniquement les groupes disponibles après vérification des empreintes. Elle ne recherche jamais d’anciens exécutables dans le cache.

Après correction des sources, `--resume-tests-from` permet de reprendre la dernière compilation partielle avec la même révision de PotPourri. Conserver le même cache Cargo et choisir deux répertoires distincts pour les archives. Le pilote vérifie les empreintes, restaure les exécutables compressés absents du cache sans écraser les autres fichiers et laisse Cargo décider des reconstructions. Il faut assez de place pour les exécutables restaurés au début de la reprise. Si Cargo déclare le programme à jour et que son empreinte reste identique, le pilote réutilise l’archive par lien physique sur le même volume. Sur un autre volume, il vérifie la copie compressée avant de la rendre disponible et conserve l’original. La reprise produit un nouveau rapport de validation.

```sh
script/test-jzedi-desktop --potpourri ../PotPourri --jobs 1 \
  --resume-tests-from /volume/externe/essai-1 --resume-limit-mib 768 \
  --test-storage /volume/externe/essai-2 --compress-tests
```

La limite optionnelle de 768 Mio dans cet exemple porte sur le volume total décompressé avant le lancement de Cargo. Si un exécutable dépasse le budget restant, Cargo le reconstruira au besoin. Prévoir séparément l’espace de compilation et d’édition des liens.

Pour un candidat à distribuer, après les contrôles du lot, préparer uniquement l’application ordinaire avec `script/jzedi-batch --potpourri ../PotPourri --app`. Cette commande ne lance ni installation ni publication. Dans un cache géré par le pilote, `script/package-jzedi-mac --prebuilt` exige une empreinte valide pour `app`. Utiliser le numéro de build avant `--prebuilt`. Une prévisualisation ou un binaire remplacé sont refusés.

## Partager la passerelle Java entre les deux dépôts

Quand PotPourri a déjà été validé, passer son dossier de confiance au pilote. Il faut les trois fichiers du même lot, `java.jar`, `demo.jar` et `bridge.sha256`. Ils proviennent du répertoire `out_dir` signalé par le message Cargo `build-script-executed` de PotPourri. Conserver cette copie hors du cache Cargo de Jzedi.

```sh
script/test-jzedi-desktop --potpourri ../PotPourri --jobs 1 --prepared-bridge "$BATCH/bridge"
script/jzedi-batch --potpourri ../PotPourri --reuse --prepared-bridge "$BATCH/bridge" \
  --test zed:test_double_shift_uses_default_binding_and_respects_user_keymap
```

Le script de construction de PotPourri vérifie l’empreinte des sources et des JAR avant de les intégrer, sans lancer `javac` ni `jar`. Le pilote compare ensuite les fichiers préparés et embarqués. Un dossier incomplet ou modifié met la commande en échec. La vérification protège contre une confusion entre lots. Seul un dossier préparé localement par le coordinateur doit être utilisé. Sans cette option, la compilation Java habituelle reste disponible.

## Vérifier la détection des commits

`script/test-jzedi-build-commit` utilise le script de construction de la CLI dans un petit dépôt éphémère. Le contrôle vérifie que Cargo conserve le résultat entre deux exécutions identiques, puis relit la révision après un commit, le détachement de HEAD ou un changement de `ZED_COMMIT_SHA`. Il couvre aussi les worktrees liés, les références compactées et les archives sans dossier Git. Il ne compile aucun composant de l’IDE.

## Comparer les vues sur un même binaire

Sur macOS, avec Quartz pour Python et l’autorisation de capture déjà accordée, la session d’intégration peut reprendre une prévisualisation du lot. Les deux dépôts doivent être propres et correspondre aux révisions enregistrées. Choisir un répertoire neuf en dehors des dépôts et du cache.

```sh
script/capture-jzedi-islands --potpourri ../PotPourri --output ../captures/desktop
script/capture-jzedi-islands --potpourri ../PotPourri --output ../captures/details \
  --view editor-narrow-dark --view editor-zoom-dark --view diff-unified-dark \
  --view diff-zoom-dark --view diff-split-zoom-dark --view diff-split-zoom-light \
  --view settings-dark --view settings-light --view changes-dark --view changes-light
```

Le premier appel photographie l’éditeur et le diff en clair et en sombre. Le second réutilise la même application. Le script ne lance aucune compilation. Il crée un petit projet Git local, ouvre uniquement `summary.ts` dans l’éditeur et utilise deux fichiers connus pour le diff. Chaque fenêtre utilise un profil distinct, sans mise à jour, IA, télémétrie ni serveur de langage. Le script bloque le trafic IP sortant de l’application et sélectionne une fenêtre de son propre processus. Les réglages exigent une fenêtre identifiée par son titre.

Au zoom de 150 %, `diff-zoom-dark` conserve le seuil automatique de passage à la vue unifiée. Les profils `diff-split-zoom-dark` et `diff-split-zoom-light` fixent ce seuil à zéro pour contrôler le séparateur côte à côte. Le contrôle observe la position du trait de gouttière sur les deux fichiers témoins. En mode strict, une vue imposée échoue si le trait est absent, ambigu ou du mauvais côté.

Le fichier JSON associé à chaque image indique les révisions, les empreintes, la géométrie et les réglages. Le fichier `verified.json` n’apparaît qu’après le dernier contrôle des sources et des binaires. L’option `--allow-partial` accepte explicitement une prévisualisation issue d’une compilation incomplète et conserve cette indication. Vérifier le contenu et la taille de chaque vue avant une comparaison. Une capture ne valide ni le lot de tests ni la fidélité à WebStorm.

Avec `--view changes-dark`, `--view changes-light`, `--view changes-narrow-dark` ou `--view changes-zoom-light`, un second dépôt jetable présente un ajout indexé, un fichier modifié et un fichier non suivi. Le premier lancement initialise le profil de test. Une fois le processus arrêté, le pilote vérifie l’identité du projet unique avant d’y sélectionner le panneau Git. Le second lancement capture le panneau restauré sans envoyer de raccourcis clavier aux applications.

Les contrôles de sélection des fenêtres et du projet isolé se lancent avec `script/test-capture-jzedi-islands`, sans écran ni compilation.

Pour Changes, le pilote attend aussi que l’éditeur actif soit enregistré. Le second lancement restaure le dernier projet sans redonner de chemin, ce qui évite de créer une autre fenêtre avec le panneau Project. Il vérifie ensuite le panneau enregistré et le fichier ouvert.

Avec Pillow installé, le contrôle suivant mesure les barres latérales, la séparation entre les panneaux, la largeur du panneau Git et la continuité du trait sous les onglets. Il lit les fichiers PNG originaux et vérifie leurs empreintes. L’option `--strict` provoque un échec en cas d’écart. Chaque appel doit viser les captures d’une même prévisualisation.

```sh
script/check-jzedi-render --strict ../captures/desktop/editor-*.png ../captures/desktop/diff-*.png
script/check-jzedi-render --strict ../captures/details/changes-*.png
script/test-jzedi-render
```

## Rejouer sans lancer Cargo

```sh
script/jzedi-batch --potpourri ../PotPourri --reuse --test ui:workspace_surfaces_follow_ui_zoom
```

Le rejeu vérifie les révisions, la présence et les empreintes des fichiers nécessaires. Si la vérification échoue, il s’arrête sans reconstruire. Le coordinateur peut choisir un autre filtre sur une crate déjà préparée. Les tests qui lancent eux-mêmes un compilateur restent réservés au coordinateur.

Pour les essais macOS du plugin Kubernetes, le coordinateur prépare une seule fois le faux kubectl du dépôt PotPourri dans un sous-dossier neuf du lot. Les scénarios partagent uniquement ce binaire. Les profils et données des tests restent séparés.

```sh
export POTPOURRI_KUBECTL_FIXTURE="$CARGO_TARGET_DIR/fixtures/batch-01/kubectl"
../PotPourri/script/test-kubernetes-plugin-mac --prepare-kubectl "$POTPOURRI_KUBECTL_FIXTURE"
```

Avec cette variable, un binaire absent, périmé ou corrompu arrête le rejeu. Le banc n’invoque pas le compilateur de secours. La suite Java du pont reste centralisée. Elle compile ses classes de test en une passe, puis démarre des JVM distinctes pour les scénarios qui nécessitent un état vierge.

## Vérifier le pilote

`script/test-jzedi-batch` vérifie le regroupement, les verrous, la sélection des tests et les refus de réutilisation sans compiler l’IDE. Le script de packaging macOS prend aussi en compte `CARGO_TARGET_DIR` lors de la sélection du binaire précompilé. Il compile toujours le lanceur natif et reste sous la responsabilité du coordinateur.

## Vérifier Vitest dans deux worktrees

À partir d’une installation de test Vitest 3.2.x avec ses dépendances, lancer `script/test-jzedi-vitest /chemin/vers/node_modules/vitest`. La sonde crée un dépôt jetable avec deux worktrees, conserve le reporter du projet et compare la ligne de déclaration à celle de l’assertion. Elle exécute les pilotes de relance et de débogage avec Node, puis vérifie que les sélections périmées, ambiguës ou issues de la mauvaise racine n’exécutent aucun test. Elle ne lance ni installation ni compilation de Jzedi. Le raccordement du débogueur graphique demande encore un essai dans l’application.

Avec l’adaptateur JavaScript de test déjà installé, on peut aussi vérifier un arrêt TypeScript suivi de Continue. Le serveur DAP écoute en local et le script crée deux dossiers de test jetables. Fournir deux chemins de travail hors des dépôts. Choisir un chemin court pour les sockets.

```sh
script/test-jzedi-vitest-dap --js-debug "$JS_DEBUG/src/dapDebugServer.js" \
  --vitest "$PROJECT/node_modules/vitest" --scratch "$BATCH" --socket-tmp "$TMPDIR"
```

Le test exige deux arrêts sur la ligne 4 de fichiers homonymes. Il vérifie la pile, le répertoire de travail, le processus enfant et une variable locale. Après Continue, seul le projet choisi doit avoir exécuté l’assertion. Ce contrôle du protocole complète les tests des panneaux GPUI.

## Comparer les thèmes à une installation macOS

`script/check-jzedi-islands "/Applications/WebStorm.app" --strict` compare le rayon et l’espacement des panneaux, les couleurs de l’éditeur, les états Git et la coloration syntaxique pris en charge par l’importeur. Le rapport JSON distingue la variante sombre de la variante claire et indique les dimensions de repli des bordures relevées par `javap`. L’audit suit le nom de schéma déclaré dans le thème. Le fichier `Light.xml` peut appartenir à un autre schéma.

Le mode strict signale un écart ou un relevé de bordures manquant. Pour comparer une autre version d’IntelliJ, omettre `--strict` et examiner les valeurs divergentes. Les contrôles portent sur les ressources et les constantes. Pour vérifier le rendu, comparer des captures avec la même fenêtre, la même échelle, le même fichier et le même état de focus. La commande `script/test-jzedi-islands` vérifie la sélection du schéma sans avoir besoin du JDK.

## Panneau des modules sur macOS

Le coordinateur peut préparer une cible de contrôle distincte du binaire de distribution. La fonctionnalité Cargo `modules-qa` ne s’active que sur macOS en mode debug. Elle sert à ouvrir le panneau avec la commande de l’IDE et à vérifier son état. Ne pas utiliser cette cible pour une livraison.

```sh
cargo build --locked -p zed --bin jzedi --features modules-qa
script/test-jzedi-modules-mac "${CARGO_TARGET_DIR:-target}/debug/jzedi" "$OUTPUT"
```

Choisir un nouveau répertoire de résultats. Le pilote Python utilise AppKit, Quartz et Pillow. Il lance le même exécutable six fois avec les connexions IP sortantes bloquées et un profil temporaire distinct du profil utilisateur. Il vérifie la détection dans un dépôt mixte, les préférences Off puis Auto après redémarrage, l’ouverture du manifeste imbriqué et les deux barres de 35 points. Les captures sombre et claire et les résultats JSON restent dans le répertoire choisi.

Les changements de préférence passent par la méthode de configuration du panneau. Ce test ne couvre ni les clics physiques, ni les raccourcis des commandes d'édition, ni le démarrage des serveurs de langage. Le projet est créé localement avec les serveurs de langage désactivés.

## Import de profil au premier démarrage

Sur macOS, une nouvelle installation de Jzedi propose les profils détectés au premier espace de travail local. La commande **Tools → Import IDE Profile…** relance la détection sur une installation existante. **Skip** ferme le panneau sans écriture. **Import** remplace les valeurs cochées dans les réglages utilisateur de Jzedi pour tous les projets. Les fichiers sources restent en lecture seule.

Les sources sont les dossiers de configuration versionnés de la famille JetBrains et d’Android Studio, les réglages utilisateur par défaut de VS Code, Cursor, VSCodium, Windsurf et le fichier de réglages de Zed. Un dossier de configuration peut subsister après désinstallation. Le panneau affiche les valeurs reconnues, notamment le préréglage clavier, une correspondance Islands pour les thèmes reconnus, la police, l’indentation et certaines options d’enregistrement. Les réglages spécifiques à un langage, les raccourcis personnalisés, les comptes et les plugins ne sont pas migrés.

Pour les tests automatisés, inclure le filtre `zed:profile_import::` dans le lot macOS. Pour vérifier le démarrage, utiliser un HOME temporaire et un dossier de données vierge distinct. Préparer un profil WebStorm de test dans `Library/Application Support/JetBrains/WebStorm2025.3/options` et les réglages de VS Code dans `Library/Application Support/Code/User/settings.json`. Vérifier les deux lancements consécutifs avec le même dossier de données. Rejouer avec un nouveau dossier et un fichier ouvert directement. Vérifier également l’absence de fenêtre automatique dans un HOME sans profil compatible.
