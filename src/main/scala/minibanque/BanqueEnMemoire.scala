package minibanque

import java.util.UUID
import zio.{Clock, IO, Random, Ref, UIO, ZIO}

import ErreurBanque.*

object BanqueEnMemoire:
  private final case class State(accountsById: Map[UUID, Compte], history: Vector[Transaction]):
    def account(id: UUID): Either[ErreurBanque, Compte] =
      accountsById.get(id).toRight(CompteIntrouvable(id))

    def withAccount(account: Compte): State =
      copy(accountsById = accountsById.updated(account.id, account))

    def appendTransaction(transaction: Transaction): State =
      copy(history = history :+ transaction)

  /** Creates an independent service with no accounts or transactions. */
  def creer: UIO[BanqueService] =
    Ref.make(State(Map.empty, Vector.empty)).map(ref => new BanqueEnMemoire(ref))

final class BanqueEnMemoire private (ref: Ref[BanqueEnMemoire.State]) extends BanqueService:
  import BanqueEnMemoire.State

  override def creer(titulaire: String): IO[ErreurBanque, Compte] =
    for
      holder <- ZIO.fromEither(validateHolder(titulaire))
      account <- insertAccount(holder)
    yield account

  private def insertAccount(holder: String): UIO[Compte] =
    val attempt = for
      id <- Random.nextUUID
      account = Compte(id, holder, BigDecimal(0))
      inserted <- ref.modify { state =>
        if state.accountsById.contains(id) then (false, state)
        else (true, state.withAccount(account))
      }
    yield (inserted, account)

    // Retry only on an ID collision, preserving the existing account.
    attempt.repeatUntil { case (inserted, _) => inserted }.map { case (_, account) => account }

  override def modifier(id: UUID, titulaire: String): IO[ErreurBanque, Compte] =
    update { state =>
      for
        account <- state.account(id)
        holder <- validateHolder(titulaire)
      yield
        val updated = account.copy(titulaire = holder)
        (updated, state.withAccount(updated))
    }

  override def supprimer(id: UUID): IO[ErreurBanque, Unit] =
    update { state =>
      state.account(id).flatMap { account =>
        if account.solde == BigDecimal(0) then Right(((), state.copy(accountsById = state.accountsById - id)))
        else Left(SoldeNonNul(id, account.solde))
      }
    }

  override def lister: UIO[List[Compte]] =
    ref.get.map(_.accountsById.values.toList.sortBy(account => (account.titulaire, account.id.toString)))

  override def historique: UIO[Vector[Transaction]] =
    ref.get.map(_.history)

  override def deposer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      transaction <- prepareTransaction(TypeTransaction.Depot, montant, None, Some(id))
      result <- update { state =>
        state.account(id).map { account =>
          val credited = credit(account, montant)
          (transaction, state.withAccount(credited).appendTransaction(transaction))
        }
      }
    yield result

  override def retirer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      transaction <- prepareTransaction(TypeTransaction.Retrait, montant, Some(id), None)
      result <- update { state =>
        for
          account <- state.account(id)
          debited <- debit(account, montant)
        yield (transaction, state.withAccount(debited).appendTransaction(transaction))
      }
    yield result

  override def virer(source: UUID, destination: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      _ <- ZIO.fail(VirementMemeCompte(source)).when(source == destination)
      transaction <- prepareTransaction(TypeTransaction.Virement, montant, Some(source), Some(destination))
      result <- update { state =>
        for
          sourceAccount <- state.account(source)
          destinationAccount <- state.account(destination)
          debited <- debit(sourceAccount, montant)
        yield
          val credited = credit(destinationAccount, montant)
          val nextState = state.withAccount(debited).withAccount(credited).appendTransaction(transaction)
          (transaction, nextState)
      }
    yield result

  private def validateHolder(holder: String): Either[ErreurBanque, String] =
    val trimmed = holder.strip()
    Either.cond(trimmed.nonEmpty, trimmed, TitulaireInvalide)

  // Use exact decimal arithmetic without rounding, even for large balances.
  private def credit(account: Compte, amount: BigDecimal): Compte =
    account.copy(solde = BigDecimal(account.solde.bigDecimal.add(amount.bigDecimal)))

  private def debit(account: Compte, amount: BigDecimal): Either[ErreurBanque, Compte] =
    if account.solde < amount then Left(SoldeInsuffisant(account.id, account.solde, amount))
    else Right(account.copy(solde = BigDecimal(account.solde.bigDecimal.subtract(amount.bigDecimal))))

  private def prepareTransaction(
      transactionType: TypeTransaction,
      amount: BigDecimal,
      source: Option[UUID],
      destination: Option[UUID]
  ): IO[ErreurBanque, Transaction] =
    for
      _ <- ZIO.fail(MontantInvalide(amount)).when(amount <= 0 || amount.bigDecimal.stripTrailingZeros().scale() > 2)
      id <- Random.nextUUID
      // Capture the timestamp before the update. Timestamps can be out of order under concurrency.
      timestamp <- Clock.instant
    yield Transaction(id, transactionType, amount, source, destination, timestamp)

  // Apply the transition atomically and preserve the current state on failure.
  private def update[A](transition: State => Either[ErreurBanque, (A, State)]): IO[ErreurBanque, A] =
    ref.modify { state =>
      transition(state) match
        case Right((result, nextState)) => (Right(result), nextState)
        case Left(error) => (Left(error), state)
    }.absolve
