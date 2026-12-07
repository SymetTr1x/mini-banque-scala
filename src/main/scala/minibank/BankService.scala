package minibank

import java.util.UUID
import zio.{IO, UIO}

/** Domain errors that the HTTP layer can map to client responses. */
enum BankError:
  case AccountNotFound(id: UUID)
  case InsufficientFunds(id: UUID, balance: BigDecimal, amount: BigDecimal)
  case InvalidAmount(amount: BigDecimal)
  case InvalidHolder
  case SameAccountTransfer(id: UUID)
  case NonZeroBalance(id: UUID, balance: BigDecimal)

/** Shared contract for the bank service and the HTTP API. */
trait BankService:
  def create(holder: String): IO[BankError, Account]
  def update(id: UUID, holder: String): IO[BankError, Account]
  def delete(id: UUID): IO[BankError, Unit]

  /** Lists accounts sorted by holder, with UUIDs breaking ties. */
  def listAccounts: UIO[List[Account]]
  def deposit(id: UUID, amount: BigDecimal): IO[BankError, Transaction]
  def withdraw(id: UUID, amount: BigDecimal): IO[BankError, Transaction]
  def transfer(source: UUID, destination: UUID, amount: BigDecimal): IO[BankError, Transaction]

  /** Lists successful operations in commit order.
    * Concurrent operations may have timestamps in a different order.
    */
  def history: UIO[Vector[Transaction]]
