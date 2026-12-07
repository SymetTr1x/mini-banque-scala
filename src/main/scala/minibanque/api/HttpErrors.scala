package minibanque.api

import minibanque.ErreurBanque
import minibanque.ErreurBanque.*
import sttp.model.StatusCode

object HttpErrors:
  /** 404 for a missing resource, 400 for a request that can never succeed, 409 for a valid request that conflicts with the current state. */
  def fromDomain(error: ErreurBanque): (StatusCode, HttpError) = error match
    case CompteIntrouvable(id) =>
      (StatusCode.NotFound, HttpError("account_not_found", s"No account with id $id"))
    case MontantInvalide(montant) =>
      (StatusCode.BadRequest, HttpError("invalid_amount", s"Amount must be strictly positive, with at most 2 decimal places (got $montant)"))
    case TitulaireInvalide =>
      (StatusCode.BadRequest, HttpError("invalid_holder", "Account holder must not be blank"))
    case VirementMemeCompte(id) =>
      (StatusCode.BadRequest, HttpError("same_account_transfer", s"Cannot transfer from account $id to itself"))
    case SoldeInsuffisant(id, solde, montant) =>
      (StatusCode.Conflict, HttpError("insufficient_balance", s"Account $id has a balance of $solde, not enough for $montant"))
    case SoldeNonNul(id, solde) =>
      (StatusCode.Conflict, HttpError("non_zero_balance", s"Account $id has a balance of $solde, only empty accounts can be deleted"))
