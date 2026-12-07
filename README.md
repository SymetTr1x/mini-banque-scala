# Mini-banque Scala

Projet de programmation fonctionnelle à Polytech : une API REST de gestion de comptes bancaires en mémoire, écrite en Scala 3 avec ZIO et Tapir. Elle permet de créer, modifier et supprimer des comptes, de faire des dépôts, des retraits et des virements, d’exporter l’historique en CSV et de classer les comptes par solde. Le contrat de l’API est publié avec Swagger.

## Installation

Prérequis : Java 21 (ou plus récent) et [sbt](https://www.scala-sbt.org/download/). sbt télécharge lui-même Scala et toutes les dépendances au premier lancement.

```sh
git clone https://github.com/SymetTr1x/mini-banque-scala.git
cd mini-banque-scala
sbt test
```

## Lancement

```sh
sbt run
```

Le serveur écoute sur `http://localhost:8080`. La variable d’environnement `PORT` permet d’en changer, par exemple `PORT=9000 sbt run` (en PowerShell : `$env:PORT=9000; sbt run`). L’interface Swagger est disponible sur <http://localhost:8080/docs> et le contrat OpenAPI sur <http://localhost:8080/docs/docs.yaml>.

Les données sont en mémoire : un redémarrage les réinitialise.

## Endpoints

| Méthode | Chemin | Rôle | Succès | Erreurs |
|---|---|---|---|---|
| `POST` | `/accounts` | Crée un compte avec un solde nul | 201 | 400 |
| `GET` | `/accounts` | Liste les comptes | 200 | |
| `PUT` | `/accounts/{id}` | Change le titulaire | 200 | 400, 404 |
| `DELETE` | `/accounts/{id}` | Supprime un compte dont le solde est nul | 204 | 400, 404, 409 |
| `GET` | `/accounts/top?n=10` | Les `n` comptes au plus grand solde (`n` ≥ 1, 10 par défaut) | 200 | 400 |
| `POST` | `/accounts/{id}/deposit` | Dépose un montant | 201 | 400, 404 |
| `POST` | `/accounts/{id}/withdrawal` | Retire un montant | 201 | 400, 404, 409 |
| `POST` | `/transfers` | Vire un montant d’un compte à un autre, de façon atomique | 201 | 400, 404, 409 |
| `GET` | `/transactions` | Historique des opérations réussies, en JSON | 200 | |
| `GET` | `/transactions/export` | Le même historique en CSV | 200 | |

Les erreurs métier sont renvoyées en JSON, par exemple `{"error":"insufficient_balance","message":"..."}`. Une requête mal formée renvoie le code `invalid_request`.

- **404** : le compte n’existe pas.
- **400** : la requête ne peut jamais réussir (montant négatif, nul ou avec une fraction de centime, titulaire vide, virement vers le même compte, JSON ou UUID invalide).
- **409** : la requête est valide mais l’état actuel l’empêche (solde insuffisant, suppression d’un compte non vide).

## Exemples avec curl

Avec le serveur lancé et `jq` installé, dans un shell Bash (Git Bash sous Windows) :

```sh
# Créer deux comptes et garder leurs identifiants
ADA=$(curl -s -X POST localhost:8080/accounts -H 'Content-Type: application/json' -d '{"holder":"Ada"}' | jq -r .id)
GRACE=$(curl -s -X POST localhost:8080/accounts -H 'Content-Type: application/json' -d '{"holder":"Grace"}' | jq -r .id)

# Déposer, retirer, virer
curl -X POST localhost:8080/accounts/$ADA/deposit -H 'Content-Type: application/json' -d '{"amount":100}'
curl -X POST localhost:8080/accounts/$ADA/withdrawal -H 'Content-Type: application/json' -d '{"amount":20.5}'
curl -X POST localhost:8080/transfers -H 'Content-Type: application/json' \
  -d "{\"sourceAccountId\":\"$ADA\",\"destinationAccountId\":\"$GRACE\",\"amount\":30}"

# Un virement trop élevé est refusé (409) et ne modifie aucun compte
curl -i -X POST localhost:8080/transfers -H 'Content-Type: application/json' \
  -d "{\"sourceAccountId\":\"$ADA\",\"destinationAccountId\":\"$GRACE\",\"amount\":1000}"

# Consulter
curl localhost:8080/accounts
curl 'localhost:8080/accounts/top?n=1'
curl localhost:8080/transactions

# Exporter l'historique dans un fichier
curl -o transactions.csv localhost:8080/transactions/export

# Renommer, puis supprimer un compte (il doit être vide : sinon 409)
curl -X PUT localhost:8080/accounts/$GRACE -H 'Content-Type: application/json' -d '{"holder":"Grace Hopper"}'
curl -X POST localhost:8080/accounts/$GRACE/withdrawal -H 'Content-Type: application/json' -d '{"amount":30}'
curl -i -X DELETE localhost:8080/accounts/$GRACE
```

Sans `jq`, il suffit de copier l’`id` renvoyé par la création à la main.

Exemple d’export CSV :

```csv
id,type,amount,sourceAccountId,destinationAccountId,timestamp
ca0871a6-b8fd-4654-9588-34d959ffddf0,Deposit,100,,06136961-7d51-4085-ae92-30913392ed5a,2026-12-06T20:38:08.480710779Z
534d8292-1077-478b-8b1c-90a33be2c15d,Withdrawal,20.5,06136961-7d51-4085-ae92-30913392ed5a,,2026-12-06T20:38:08.498138140Z
8bd9048d-1347-44c8-8d4d-bc46fda519cd,Transfer,30,06136961-7d51-4085-ae92-30913392ed5a,f40dd556-26ec-4e8c-bfac-1910a4f20033,2026-12-06T20:38:08.511713520Z
```

## Règles métier

- Un compte démarre à zéro. Le titulaire est débarrassé des espaces aux extrémités et ne doit pas être vide. La suppression exige un solde nul.
- Les montants sont des `BigDecimal` strictement positifs et exprimables en centimes (`1.230` est accepté, `0.001` est refusé), sans plafond métier. Un virement exige deux comptes distincts et un solde suffisant sur le compte source.
- L’historique contient les opérations réussies dans leur ordre d’application, y compris celles des comptes supprimés. Les dates sont en UTC. Elles sont prises à la préparation de chaque opération : sous concurrence, seul l’ordre de l’historique fait foi.
- La liste des comptes est triée par titulaire, puis par UUID.
- Le classement trie par solde décroissant. À solde égal, il départage par titulaire puis par identifiant, pour que le résultat ne dépende pas de l’ordre interne des comptes.

## Concurrence

Les comptes et l’historique sont stockés dans un même `Ref` ZIO. Chaque opération est une fonction pure de l’état courant vers le nouvel état, appliquée par un seul `Ref.modify`. Pour un virement, cette fonction vérifie le solde, débite la source, crédite la destination et ajoute la transaction. `Ref.modify` est atomique : aucune autre opération ne peut s’intercaler, et un refus laisse l’état inchangé. Il n’y a ni verrou ni état intermédiaire visible.

L’export CSV et le classement sont des fonctions pures (`Reports`) appliquées à un instantané lu en une fois. Ils reflètent donc toujours un état cohérent, même pendant des virements.

Le test `applies 1,000 concurrent transfers between the same accounts atomically` le prouve : il lance 1 000 virements d’une unité en parallèle depuis un compte qui en contient 600. Il vérifie exactement 600 succès et 400 refus, l’absence de solde négatif, la conservation de la somme des soldes et la présence de chaque virement réussi dans l’historique.

## Tests

```sh
sbt test
```

| Fichier | Contenu |
|---|---|
| `InMemoryBankSpec` | Règles métier du service et test de concurrence |
| `ReportsSpec` | Export CSV et classement des comptes |
| `api/ApiSpec` | Routes HTTP et codes de retour, avec un service bouchonné |

## Structure

```
src/main/scala/minibank/
├── Account.scala, Transaction.scala  modèles
├── BankService.scala                 contrat du service et ADT des erreurs
├── InMemoryBank.scala                implémentation sur un Ref ZIO
├── Reports.scala                     export CSV et top N, en fonctions pures
├── Main.scala                        point d'entrée du serveur
└── api/
    ├── Endpoints.scala               description des routes (sert aussi à Swagger)
    ├── Api.scala                     branchement des routes sur le service
    ├── Dtos.scala                    corps des requêtes et codecs JSON
    └── HttpErrors.scala              erreurs métier → codes HTTP
```

## Répartition

- **A : service bancaire.** État en mémoire avec ZIO, opérations atomiques et tests de concurrence.
- **B : API REST.** Routes Tapir, JSON, codes HTTP, point d’entrée et Swagger.
- **C : fonctions pures et documentation.** Export CSV, classement par solde, tests unitaires, build et README.

Les noms et adresses des contributeurs sont dans [CONTRIBUTORS.md](CONTRIBUTORS.md).
