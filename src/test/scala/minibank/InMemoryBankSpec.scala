package minibank

import java.util.UUID
import zio.{Clock, ZIO}
import zio.test.{TestRandom, ZIOSpecDefault, assertTrue, suite, test}

import BankError.*

object InMemoryBankSpec extends ZIOSpecDefault:
  private val amount = BigDecimal("10.50")
  private val unknownId = new UUID(0, 0)

  def spec = suite("InMemoryBank")(
    test("creates, renames, and deletes an empty account") {
      for
        bank <- InMemoryBank.make
        account <- bank.create("  Ada  ")
        updated <- bank.update(account.id, "Grace")
        accounts <- bank.listAccounts
        _ <- bank.delete(account.id)
        afterDeletion <- bank.listAccounts
        history <- bank.history
      yield assertTrue(
        account.holder == "Ada",
        account.balance == BigDecimal(0),
        updated == account.copy(holder = "Grace"),
        accounts == List(updated),
        afterDeletion.isEmpty,
        history.isEmpty
      )
    },
    test("retries an account ID collision without overwriting the existing account") {
      val firstId = new UUID(0, 1)
      val nextId = new UUID(0, 2)

      for
        _ <- TestRandom.feedUUIDs(firstId, firstId, nextId)
        bank <- InMemoryBank.make
        first <- bank.create("Ada")
        second <- bank.create("Grace")
        accounts <- bank.listAccounts
      yield assertTrue(first.id == firstId, second.id == nextId, accounts == List(first, second))
    },
    test("rejects blank account holders") {
      for
        bank <- InMemoryBank.make
        creation <- bank.create("  ").either
        account <- bank.create("Ada")
        updateResult <- bank.update(account.id, "\t").either
        accounts <- bank.listAccounts
      yield assertTrue(
        creation == Left(InvalidHolder),
        updateResult == Left(InvalidHolder),
        accounts == List(account)
      )
    },
    test("lists accounts by holder and then UUID") {
      for
        bank <- InMemoryBank.make
        grace <- bank.create("Grace")
        firstAda <- bank.create("Ada")
        secondAda <- bank.create("Ada")
        accounts <- bank.listAccounts
      yield
        val adas = List(firstAda, secondAda).sortBy(_.id.toString)
        assertTrue(accounts == adas :+ grace)
    },
    test("records deposits, withdrawals, and transfers in commit order") {
      for
        bank <- InMemoryBank.make
        source <- bank.create("Ada")
        destination <- bank.create("Grace")
        timestamp <- Clock.instant
        deposit <- bank.deposit(source.id, amount)
        withdrawal <- bank.withdraw(source.id, BigDecimal("1.25"))
        transfer <- bank.transfer(source.id, destination.id, BigDecimal("9.25"))
        accounts <- bank.listAccounts
        history <- bank.history
      yield assertTrue(
        accounts.toSet == Set(source, destination.copy(balance = BigDecimal("9.25"))),
        history == Vector(deposit, withdrawal, transfer),
        history.map(_.id).distinct.size == 3,
        history.forall(_.timestamp == timestamp),
        deposit.transactionType == TransactionType.Deposit,
        deposit.sourceAccountId.isEmpty,
        deposit.destinationAccountId.contains(source.id),
        withdrawal.transactionType == TransactionType.Withdrawal,
        withdrawal.sourceAccountId.contains(source.id),
        withdrawal.destinationAccountId.isEmpty,
        transfer.transactionType == TransactionType.Transfer,
        transfer.amount == BigDecimal("9.25"),
        transfer.sourceAccountId.contains(source.id),
        transfer.destinationAccountId.contains(destination.id)
      )
    },
    test("rejects invalid operations without changing accounts or history") {
      for
        bank <- InMemoryBank.make
        source <- bank.create("Ada")
        destination <- bank.create("Grace")
        deposit <- bank.deposit(source.id, amount)
        negativeDeposit <- bank.deposit(source.id, BigDecimal(-1)).either
        zeroWithdrawal <- bank.withdraw(source.id, BigDecimal(0)).either
        negativeTransfer <- bank.transfer(source.id, destination.id, BigDecimal(-1)).either
        excessiveWithdrawal <- bank.withdraw(source.id, BigDecimal(11)).either
        excessiveTransfer <- bank.transfer(source.id, destination.id, BigDecimal(11)).either
        sameAccount <- bank.transfer(source.id, source.id, amount).either
        unknownDestination <- bank.transfer(source.id, unknownId, amount).either
        unknownSource <- bank.transfer(unknownId, destination.id, amount).either
        deletion <- bank.delete(source.id).either
        accounts <- bank.listAccounts
        history <- bank.history
      yield assertTrue(
        negativeDeposit == Left(InvalidAmount(BigDecimal(-1))),
        zeroWithdrawal == Left(InvalidAmount(BigDecimal(0))),
        negativeTransfer == Left(InvalidAmount(BigDecimal(-1))),
        excessiveWithdrawal == Left(InsufficientFunds(source.id, amount, BigDecimal(11))),
        excessiveTransfer == excessiveWithdrawal,
        sameAccount == Left(SameAccountTransfer(source.id)),
        unknownDestination == Left(AccountNotFound(unknownId)),
        unknownSource == Left(AccountNotFound(unknownId)),
        deletion == Left(NonZeroBalance(source.id, amount)),
        accounts.toSet == Set(source.copy(balance = amount), destination),
        history == Vector(deposit)
      )
    },
    test("rejects fractions of a cent and accepts trailing decimal zeros") {
      val fraction = BigDecimal("0.001")
      val exactAmount = BigDecimal("1.230")

      for
        bank <- InMemoryBank.make
        source <- bank.create("Ada")
        destination <- bank.create("Grace")
        deposit <- bank.deposit(source.id, exactAmount)
        invalidDeposit <- bank.deposit(source.id, fraction).either
        invalidWithdrawal <- bank.withdraw(source.id, fraction).either
        invalidTransfer <- bank.transfer(source.id, destination.id, fraction).either
        accounts <- bank.listAccounts
        history <- bank.history
      yield assertTrue(
        invalidDeposit == Left(InvalidAmount(fraction)),
        invalidWithdrawal == invalidDeposit,
        invalidTransfer == invalidDeposit,
        accounts == List(source.copy(balance = exactAmount), destination),
        history == Vector(deposit)
      )
    },
    test("preserves decimal places beyond BigDecimal's default precision") {
      val initialAmount = BigDecimal("1234567890123456789012345678901234567890")
      val cent = BigDecimal("0.01")

      for
        bank <- InMemoryBank.make
        source <- bank.create("Ada")
        destination <- bank.create("Grace")
        _ <- bank.deposit(source.id, initialAmount)
        _ <- bank.deposit(source.id, cent)
        afterDeposit <- bank.listAccounts
        _ <- bank.transfer(source.id, destination.id, cent)
        accounts <- bank.listAccounts
      yield assertTrue(
        afterDeposit.find(_.id == source.id).exists(_.balance == BigDecimal("1234567890123456789012345678901234567890.01")),
        accounts.toSet == Set(source.copy(balance = initialAmount), destination.copy(balance = cent))
      )
    },
    test("applies 1,000 concurrent transfers between the same accounts atomically") {
      val unit = BigDecimal(1)
      val initialBalance = BigDecimal(600)

      for
        bank <- InMemoryBank.make
        source <- bank.create("Ada")
        destination <- bank.create("Grace")
        _ <- bank.deposit(source.id, initialBalance)
        results <- ZIO.foreachPar(1 to 1000)(_ => bank.transfer(source.id, destination.id, unit).either)
        accounts <- bank.listAccounts
        history <- bank.history
      yield
        val successful = results.collect { case Right(transaction) => transaction }
        val failures = results.collect { case Left(error) => error }
        val transfers = history.filter(_.transactionType == TransactionType.Transfer)
        assertTrue(
          successful.size == 600,
          failures.size == 400,
          failures.forall(_ == InsufficientFunds(source.id, BigDecimal(0), unit)),
          accounts.forall(_.balance >= 0),
          accounts.map(_.balance).sum == initialBalance,
          accounts.toSet == Set(source, destination.copy(balance = initialBalance)),
          history.size == 601,
          transfers.size == 600,
          transfers.map(_.id).distinct.size == 600,
          transfers.toSet == successful.toSet
        )
    }
  )
