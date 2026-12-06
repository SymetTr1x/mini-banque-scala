package minibanque

/** Rapports calculés à partir d'un instantané des données.
  *
  * Ce sont des fonctions pures : elles ne lisent pas l'état de la banque et ne produisent aucun effet. L'appelant lit
  * l'historique ou les comptes avec un seul `Ref.get` puis les passe ici. Chaque rapport repose donc sur un état
  * cohérent, même si des virements s'exécutent en parallèle.
  */
object Rapports:

  /** Colonnes de l'export, dans l'ordre des champs de [[Transaction]]. */
  val enTeteCsv: String = "id,type,montant,compteSource,compteDest,date"

  /** Exporte l'historique au format CSV, une transaction par ligne, dans l'ordre reçu.
    *
    * La première ligne contient les noms des colonnes. Chaque ligne se termine par `\n`, la dernière comprise. Un compte
    * absent (source d'un dépôt, destination d'un retrait) donne un champ vide. Les montants sont écrits sans notation
    * scientifique et les dates au format ISO 8601 en UTC.
    *
    * Aucun champ ne peut contenir de virgule, de guillemet ni de retour à la ligne (UUID, type, nombre, date). L'échappement
    * CSV est donc inutile ici. Il deviendrait nécessaire si l'on ajoutait une colonne de texte libre comme le titulaire.
    */
  def exporterCsv(transactions: Seq[Transaction]): String =
    val lignes = enTeteCsv +: transactions.map(ligneCsv)
    lignes.mkString("", "\n", "\n")

  private def ligneCsv(t: Transaction): String =
    List(
      t.id.toString,
      t.typeTransaction.toString,
      // toPlainString évite les écritures comme « 1E+3 » qu'un tableur interpréterait mal.
      t.montant.bigDecimal.toPlainString,
      t.compteSource.fold("")(_.toString),
      t.compteDest.fold("")(_.toString),
      t.date.toString
    ).mkString(",")

  /** Renvoie les `n` comptes les mieux dotés, du plus grand solde au plus petit.
    *
    * À solde égal, les comptes sont départagés par titulaire puis par identifiant. Le résultat ne dépend donc pas de
    * l'ordre d'entrée, qui vient d'une `Map` sans ordre garanti. Si `n` est négatif ou nul, la liste est vide. S'il
    * dépasse le nombre de comptes, tous les comptes sont renvoyés.
    */
  def topComptes(comptes: Seq[Compte], n: Int): List[Compte] =
    if n <= 0 then Nil
    else comptes.sorted(using ordreParSoldeDecroissant).take(n).toList

  private val ordreParSoldeDecroissant: Ordering[Compte] =
    Ordering
      .by[Compte, BigDecimal](_.solde)
      .reverse
      .orElseBy(_.titulaire)
      .orElseBy(_.id)
