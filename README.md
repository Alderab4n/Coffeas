# Caisse café — application Android de comptes prépayés

Une tablette posée près de la machine à café. Chaque collègue a sa case avec son solde.
Il touche sa case, tape son code à 4 chiffres, choisit ce qu'il prend, et le montant est déduit.

## Utilisation au quotidien

| Qui | Action |
|---|---|
| Collègue | Touche sa case → code → touche les produits (+1 à chaque appui, « − » pour retirer) → **Valider** |
| Espace perso | Sur tablette en paysage, le panneau de droite montre ses badges, sa progression vers les prochains et ses dernières consommations. Sur téléphone : bouton 👤 en haut à droite. |
| Admin | ⚙ en haut à droite → code admin à **6 chiffres** (**000000** par défaut, à changer tout de suite dans *Réglages*) |

### Administration
- **Comptes** : créer un compte (photo, nom, code à 4 chiffres, solde de départ), **Recharger** (espèces / virement / correction), modifier le nom ou le code, supprimer (l'historique est conservé).
- **Produits** : photo ou emoji, prix, masquer un produit (interrupteur) sans perdre l'historique.
- **Stocks** : activer le suivi par produit, **+ Réappro** pour ajouter des unités, inventaire (quantité réelle), seuil d'alerte « à racheter ». Le stock baisse à chaque consommation ; à 0 le produit est grisé « Épuisé ». Annuler une consommation remet le stock.
- **Badges** : emoji ou photo, nom, description et condition — à la main, nombre de consommations, nombre d'un produit précis, montant dépensé ou montant rechargé. Les badges automatiques sont gagnés tout seuls (et aussi par ceux qui remplissent déjà la condition à la création). **Attribuer** permet de donner ou retirer un badge à la main.
- **Apparence** : nom de la caisse, icône en haut à droite de l'accueil (photo ou emoji), fond d'écran (défaut, couleur ou photo), avec aperçu.
- **Historique** : toutes les opérations, filtrables par collègue. La croix annule une opération et rembourse le solde. **Exporter** envoie un CSV (ouvrable dans Excel) par mail, Drive…
- **Bilan** : quantités consommées par produit sur 7 j / 30 j / le mois, pour racheter les stocks. Total rechargé, total des soldes, comptes à découvert.
- **Réglages** : interdire le solde négatif ou tolérer un découvert maximum ; changer le code admin.

### Photos
Dans la fiche d'un compte ou d'un produit : **Choisir une photo** ouvre la galerie de la tablette (aucune autorisation demandée). La photo est copiée dans l'app et réduite à 512 px ; l'original n'est pas modifié. **Retirer la photo** revient aux initiales (comptes) ou à l'emoji (produits).

### Sécurité
- Codes stockés hachés (SHA-256), jamais en clair.
- 3 codes faux → pavé bloqué 30 s.
- Retour automatique à l'accueil après 60 s sans action (et 5 min en administration).
- Écran toujours allumé. Conseil : activez l'**épinglage d'application** d'Android pour bloquer la tablette sur la caisse.

Données stockées localement sur la tablette (SQLite), aucune connexion Internet nécessaire.
Pensez à exporter l'historique de temps en temps comme sauvegarde.

## Installer sur la tablette

Chaque push sur `main` compile automatiquement l'APK (GitHub Actions) et le publie dans la release **latest** :
sur la tablette, ouvrez la page *Releases* du dépôt GitHub, téléchargez **CaisseCafe.apk**, ouvrez-le
et autorisez l'installation depuis cette source. Les mises à jour s'installent par-dessus sans perdre les données
(clé de signature fixe `app/caisse.keystore`).

## Compiler

Le plus simple : ouvrir ce dossier `CaisseCafe` dans **Android Studio**, puis *Build › Build APK(s)*.
L'APK se trouve dans `app/build/outputs/apk/debug/app-debug.apk` ; copiez-le sur la tablette et installez-le
(autoriser « sources inconnues »).

Technique : Kotlin, Jetpack Compose (Material 3), SQLite. Android 8.0+ (minSdk 26).
