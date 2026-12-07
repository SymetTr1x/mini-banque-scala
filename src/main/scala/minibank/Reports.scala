package minibank

/** Reports computed from a snapshot of the data.
  *
  * These are pure functions: they do not read the bank state and have no effects. The caller reads the history or the
  * accounts with a single `Ref.get` and passes them here, so each report is based on a consistent state, even while
  * transfers run concurrently.
  */
object Reports:

  /** Export columns, in the order of the fields of [[Transaction]]. */
  val csvHeader: String = "id,type,amount,sourceAccountId,destinationAccountId,timestamp"

  /** Exports the history as CSV, one transaction per line, in the order received.
    *
    * The first line holds the column names. Every line ends with `\n`, the last one included. A missing account (source
    * of a deposit, destination of a withdrawal) gives an empty field. Amounts are written without scientific notation
    * and dates in ISO 8601 format, in UTC.
    *
    * No field can contain a comma, a quote or a line break (UUID, type, number, date), so CSV escaping is not needed
    * here. It would become necessary if a free-text column such as the holder were added.
    */
  def exportCsv(transactions: Seq[Transaction]): String =
    val lines = csvHeader +: transactions.map(csvLine)
    lines.mkString("", "\n", "\n")

  private def csvLine(t: Transaction): String =
    List(
      t.id.toString,
      t.transactionType.toString,
      // toPlainString avoids forms such as "1E+3" that a spreadsheet would misread.
      t.amount.bigDecimal.toPlainString,
      t.sourceAccountId.fold("")(_.toString),
      t.destinationAccountId.fold("")(_.toString),
      t.timestamp.toString
    ).mkString(",")

  /** Returns the `n` accounts with the highest balance, from the largest balance to the smallest.
    *
    * Equal balances are ordered by holder, then by id, so the result does not depend on the input order, which comes
    * from a `Map` with no guaranteed order. If `n` is zero or negative, the list is empty. If it exceeds the number of
    * accounts, all accounts are returned.
    */
  def topAccounts(accounts: Seq[Account], n: Int): List[Account] =
    if n <= 0 then Nil
    else accounts.sorted(using byBalanceDescending).take(n).toList

  private val byBalanceDescending: Ordering[Account] =
    Ordering
      .by[Account, BigDecimal](_.balance)
      .reverse
      .orElseBy(_.holder)
      .orElseBy(_.id)
