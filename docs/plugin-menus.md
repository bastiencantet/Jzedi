# Menus des extensions IntelliJ

Depuis **Tools → Plugin Marketplace → Marketplace**, installer une archive officielle gratuite. Jzedi recharge les contributions en arrière-plan au lancement, après installation et après suppression. Les intégrations de services marquées « native » dans **Tested** sont indépendantes de ces archives.

Le lecteur suit les modules déclarés dans `content`, les groupes, les références, les séparateurs et les contributions `add-to-group`. Il utilise les textes XML et les clés de base des fichiers de messages. Les positions relatives sont résolues dans un même groupe du plugin. Les menus de l’hôte reçoivent les nouvelles entrées à la fin. Les emplacements inconnus ne sont pas ajoutés à la barre de menus.

| Archive examinée | Emplacement déclaré | Exemple |
| --- | --- | --- |
| Docker 262.13037.25 | Tools → Services → Docker | Docker Connection |
| Kubernetes 252.28539.170 | Tools → Services → Kubernetes | Add Clusters |
| String Manipulation 9.16.0 | Edit → String Manipulation | Switch Case |

Un libellé visible ne garantit pas que son action fonctionne. Une classe absente du catalogue d’actions de la passerelle reste désactivée. Les actions Java candidates exigent toujours la confirmation avant exécution. Les fabriques de fenêtres, les groupes construits dynamiquement en Java et les menus contextuels de l’éditeur ne sont pas rendus. Les sous-menus Docker et Kubernetes n’exécutent pas leurs services IntelliJ.

## Maintenance

Le fichier `crates/extensions_ui/src/plugin_store/contributions.rs` est une copie de `src/contributions.rs` de PotPourri, conservée pour que la branche locale compile avec la révision Git publique déjà épinglée. Une fois la nouvelle révision publiée, remplacer la copie par un import de `potpourri::contributions`. Pour vérifier une archive sans exécuter son code, lancer `cargo run --locked --example inspect_menus -- plugin.zip` dans PotPourri.
