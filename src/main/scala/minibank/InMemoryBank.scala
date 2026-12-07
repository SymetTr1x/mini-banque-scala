package minibank

import java.util.UUID
import zio.{Clock, IO, Random, Ref, UIO, ZIO}

import BankError.*

object InMemoryBank:
  private final case class State(accountsById: Map[UUID, Account], history: Vector[Transaction]):
    def account(id: UUID): Either[BankError, Account] =
      accountsById.get(id).toRight(AccountNotFound(id))

    def withAccount(account: Account): State =
      copy(accountsById = accountsById.updated(account.id, account))

    def appendTransaction(transaction: Transaction): State =
      copy(history = history :+ transaction)

  /** Creates an independent service with no accounts or transactions. */
  def make: UIO[BankService] =
    Ref.make(State(Map.empty, Vector.empty)).map(ref => new InMemoryBank(ref))

final class InMemoryBank private (ref: Ref[InMemoryBank.State]) extends BankService:
  import InMemoryBank.State

  override def create(holder: String): IO[BankError, Account] =
    for
      validatedHolder <- ZIO.fromEither(validateHolder(holder))
      account <- insertAccount(validatedHolder)
    yield account

  private def insertAccount(holder: String): UIO[Account] =
    val attempt = for
      id <- Random.nextUUID
      account = Account(id, holder, BigDecimal(0))
      inserted <- ref.modify { state =>
        if state.accountsById.contains(id) then (false, state)
        else (true, state.withAccount(account))
      }
    yield (inserted, account)

    // Retry only on an ID collision, preserving the existing account.
    attempt.repeatUntil { case (inserted, _) => inserted }.map { case (_, account) => account }

  override def update(id: UUID, holder: String): IO[BankError, Account] =
    applyTransition { state =>
      for
        account <- state.account(id)
        validatedHolder <- validateHolder(holder)
      yield
        val updated = account.copy(holder = validatedHolder)
        (updated, state.withAccount(updated))
    }

  override def delete(id: UUID): IO[BankError, Unit] =
    applyTransition { state =>
      state.account(id).flatMap { account =>
        if account.balance == BigDecimal(0) then Right(((), state.copy(accountsById = state.accountsById - id)))
        else Left(NonZeroBalance(id, account.balance))
      }
    }

  override def listAccounts: UIO[List[Account]] =
    ref.get.map(_.accountsById.values.toList.sortBy(account => (account.holder, account.id.toString)))

  override def history: UIO[Vector[Transaction]] =
    ref.get.map(_.history)

  override def deposit(id: UUID, amount: BigDecimal): IO[BankError, Transaction] =
    for
      transaction <- prepareTransaction(TransactionType.Deposit, amount, None, Some(id))
      result <- applyTransition { state =>
        state.account(id).map { account =>
          val credited = credit(account, amount)
          (transaction, state.withAccount(credited).appendTransaction(transaction))
        }
      }
    yield result

  override def withdraw(id: UUID, amount: BigDecimal): IO[BankError, Transaction] =
    for
      transaction <- prepareTransaction(TransactionType.Withdrawal, amount, Some(id), None)
      result <- applyTransition { state =>
        for
          account <- state.account(id)
          debited <- debit(account, amount)
        yield (transaction, state.withAccount(debited).appendTransaction(transaction))
      }
    yield result

  override def transfer(source: UUID, destination: UUID, amount: BigDecimal): IO[BankError, Transaction] =
    for
      _ <- ZIO.fail(SameAccountTransfer(source)).when(source == destination)
      transaction <- prepareTransaction(TransactionType.Transfer, amount, Some(source), Some(destination))
      result <- applyTransition { state =>
        for
          sourceAccount <- state.account(source)
          destinationAccount <- state.account(destination)
          debited <- debit(sourceAccount, amount)
        yield
          val credited = credit(destinationAccount, amount)
          val nextState = state.withAccount(debited).withAccount(credited).appendTransaction(transaction)
          (transaction, nextState)
      }
    yield result

  private def validateHolder(holder: String): Either[BankError, String] =
    val trimmed = holder.strip()
    Either.cond(trimmed.nonEmpty, trimmed, InvalidHolder)

  // Use exact decimal arithmetic without rounding, even for large balances.
  private def credit(account: Account, amount: BigDecimal): Account =
    account.copy(balance = BigDecimal(account.balance.bigDecimal.add(amount.bigDecimal)))

  private def debit(account: Account, amount: BigDecimal): Either[BankError, Account] =
    if account.balance < amount then Left(InsufficientFunds(account.id, account.balance, amount))
    else Right(account.copy(balance = BigDecimal(account.balance.bigDecimal.subtract(amount.bigDecimal))))

  private def prepareTransaction(
      transactionType: TransactionType,
      amount: BigDecimal,
      source: Option[UUID],
      destination: Option[UUID]
  ): IO[BankError, Transaction] =
    for
      _ <- ZIO.fail(InvalidAmount(amount)).when(amount <= 0 || amount.bigDecimal.stripTrailingZeros().scale() > 2)
      id <- Random.nextUUID
      // Capture the timestamp before the update. Timestamps can be out of order under concurrency.
      timestamp <- Clock.instant
    yield Transaction(id, transactionType, amount, source, destination, timestamp)

  // Apply the transition atomically and preserve the current state on failure.
  private def applyTransition[A](transition: State => Either[BankError, (A, State)]): IO[BankError, A] =
    ref.modify { state =>
      transition(state) match
        case Right((result, nextState)) => (Right(result), nextState)
        case Left(error) => (Left(error), state)
    }.absolve
