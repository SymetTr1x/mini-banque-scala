# Mini-banque Scala

Projet de programmation fonctionnelle à Polytech. L’objectif est de réaliser une API REST de gestion de comptes bancaires en mémoire. Elle permettra de créer, modifier et supprimer des comptes, d’effectuer des dépôts, des retraits et des virements, d’exporter l’historique en CSV et de classer les comptes par solde.

## Installation

Installer Java 21 et sbt, puis exécuter `sbt test` à la racine du dépôt. Le projet reprend les versions de Scala et de ZIO utilisées dans les exercices du cours.

Une fois l’API intégrée, le serveur démarrera avec `sbt run`. Les exemples de requêtes seront ajoutés avec les routes.

## Répartition

- **A — Service bancaire.** État en mémoire avec ZIO, opérations atomiques et tests de concurrence.
- **B — API REST.** Routes Tapir, JSON, codes HTTP et point d’entrée. Swagger si le temps le permet.
- **C — Fonctions pures et documentation.** Export CSV, classement par solde, tests unitaires, build et exemples d’utilisation.

## Contrat commun à valider en équipe

- Modèles `Compte` et `Transaction`, ADT des erreurs et signatures de `BanqueService`, y compris la lecture de l’historique.
- Proposition pour les comptes. La création initialise le solde à zéro, la modification change le titulaire et la suppression exige un solde nul.
- Proposition pour les opérations. Les montants doivent être strictement positifs et un virement exige deux comptes distincts.
- Proposition pour la concurrence. Conserver les comptes et l’historique dans un même `Ref[EtatBanque]`. Un seul `Ref.modify` applique les deux changements de solde et ajoute la transaction.
