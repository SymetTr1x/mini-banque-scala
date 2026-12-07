# Mini-banque Scala

Projet de programmation fonctionnelle à Polytech. L’objectif est de réaliser une API REST de gestion de comptes bancaires en mémoire. Elle permettra de créer, modifier et supprimer des comptes, d’effectuer des dépôts, des retraits et des virements, d’exporter l’historique en CSV et de classer les comptes par solde.

## Installation

Installer Java 21 et sbt. Depuis un terminal avec accès au dépôt, exécuter les commandes suivantes. Le projet reprend les versions de Scala et de ZIO utilisées dans les exercices du cours.

```sh
git clone https://github.com/SymetTr1x/mini-banque-scala.git
cd mini-banque-scala
sbt test
```

Le projet utilise l’arborescence standard de sbt. Les sources sont dans `src/main/scala/minibanque`, les tests dans `src/test/scala/minibanque`.

## Service bancaire

L’API HTTP peut créer une seule instance du service avec `minibanque.BanqueEnMemoire.creer` au démarrage et la partager entre les routes. Les tests de routes peuvent fournir une implémentation de `minibanque.BanqueService` avec des réponses prédéfinies.

- Un compte démarre à zéro. Le titulaire est normalisé en retirant les espaces aux extrémités, puis doit rester non vide. La modification porte sur le titulaire. La suppression exige un solde nul.
- `lister` trie les comptes par titulaire, puis par UUID en cas d’égalité.
- Les montants des dépôts, retraits et virements doivent être strictement positifs et exprimables en centimes. Par exemple, `1.230` est accepté et `0.001` donne `MontantInvalide`. Les montants utilisent `BigDecimal` sans plafond métier. Un virement exige deux comptes distincts et un solde suffisant sur le compte source.
- `deposer`, `retirer` et `virer` renvoient la transaction enregistrée. `historique` renvoie les opérations réussies dans leur ordre d’application, y compris celles des comptes supprimés. La date UTC est capturée lors de la préparation de chaque opération et peut donc suivre un ordre différent sous concurrence. Pour reproduire l’ordre d’application dans un export, conserver l’ordre renvoyé par `historique`.
- `CompteIntrouvable` peut être renvoyée en HTTP 404. `MontantInvalide`, `TitulaireInvalide` et `VirementMemeCompte` correspondent à HTTP 400. `SoldeInsuffisant` et `SoldeNonNul` correspondent à HTTP 409.

## Concurrence

Les comptes et l’historique sont stockés en mémoire dans un même `Ref` ZIO. Un seul `Ref.modify` vérifie le solde courant, applique le débit et le crédit, puis ajoute la transaction. Un refus conserve l’état courant. Un redémarrage réinitialise les données.

Le test de concurrence lance 1 000 virements d’une unité entre deux comptes, avec 600 unités au départ. Il vérifie 600 succès, 400 refus, la conservation de la somme des soldes et la présence de chaque virement réussi dans l’historique.

## Répartition

- **A — Service bancaire.** État en mémoire avec ZIO, opérations atomiques et tests de concurrence.
- **B — API REST.** Routes Tapir, JSON, codes HTTP et point d’entrée. Swagger si le temps le permet.
- **C — Fonctions pures et documentation.** Export CSV, classement par solde, tests unitaires, build et exemples d’utilisation.

Le démarrage via `sbt run` dépend du point d’entrée de la partie B.
