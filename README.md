# PDF Typo — lecteur et éditeur de texte PDF pour Android

Application Android (Kotlin + Jetpack Compose) qui :

1. **ouvre un PDF** (bouton « Ouvrir » ou « Ouvrir avec… » depuis un gestionnaire de fichiers) ;
2. **reconnaît les typographies** : nom de police, famille, gras/italique, catégorie (serif, sans serif, chasse fixe), taille en points, couleur, police intégrée ou non ;
3. **surligne chaque bloc de texte** avec une couleur par typographie (bouton œil pour masquer) ;
4. **liste les polices** du document (bouton « Tt ») avec leurs tailles et leur nombre d'occurrences ; toucher une police filtre l'affichage sur celle-ci ;
5. **modifie le texte** : toucher un bloc ouvre un éditeur qui reprend la police, la taille et la couleur d'origine ;
6. **annuler** les modifications une par une, puis **enregistrer** le PDF modifié où tu veux.

## Compiler l'APK

### Option A : Android Studio
1. Ouvrir le dossier `PdfTypo` dans Android Studio (Ladybug ou plus récent).
2. Laisser Gradle synchroniser (il télécharge Gradle 8.10.2, AGP 8.7.3, PdfBox-Android).
3. *Build → Build APK(s)* → `app/build/outputs/apk/debug/app-debug.apk`.

### Option B : GitHub Actions (sans rien installer)
1. Pousser le dossier dans un dépôt GitHub.
2. L'onglet *Actions* lance « Build APK » automatiquement.
3. Télécharger l'artefact `PdfTypo-apk` et l'installer sur le téléphone (autoriser les sources inconnues).

> Sur un poste d'entreprise avec inspection SSL, Gradle peut échouer à télécharger les dépendances : il faut alors importer le certificat du proxy dans le JDK, ou passer par l'option B.

## Comment fonctionne la modification

Un PDF ne contient pas de « paragraphes » éditables : le texte est une suite de glyphes positionnés. L'application :

1. extrait chaque glyphe avec sa police, sa taille et sa couleur (PdfBox), puis regroupe les glyphes de même style sur une même ligne en **blocs** ;
2. lors d'une modification, **masque l'ancien bloc** avec un rectangle blanc ;
3. **réécrit le nouveau texte** au même endroit, même taille, même couleur :
   - avec la **police d'origine** si elle contient tous les caractères nécessaires ;
   - sinon avec la **police standard la plus proche** (Helvetica, Times ou Courier, en gras/italique selon la typographie reconnue). Un message l'indique.

## Limites connues

- Les polices intégrées en **sous-ensemble** (cas le plus fréquent) ne contiennent que les lettres déjà utilisées dans le document : une nouvelle lettre déclenche le remplacement par la police standard.
- Le masquage est **blanc** : sur un fond coloré ou une image, le rectangle sera visible.
- Un texte **plus long** que l'original peut chevaucher le contenu voisin (pas de recomposition du paragraphe).
- Les pages **pivotées** (rotation 90°/270°) et les PDF **scannés** (texte en image, sans OCR) ne sont pas pris en charge pour l'édition.
- Les PDF protégés par **mot de passe d'ouverture** ne s'ouvrent pas.

## Structure

```
app/src/main/java/com/claude/pdftypo/
├── MainActivity.kt        Interface Compose (visionneuse, surlignage, panneau des polices, éditeur)
├── EditorViewModel.kt     Chargement, rendu des pages (PdfRenderer), historique, export
└── pdf/
    ├── PdfAnalyzer.kt     Extraction des blocs de texte et reconnaissance des typographies
    └── PdfEditor.kt       Réécriture du texte dans le PDF
```

Dépendances : Jetpack Compose (Material 3), [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) 2.0.27.0. minSdk 26 (Android 8.0).
