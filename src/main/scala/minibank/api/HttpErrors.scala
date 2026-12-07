package minibank.api

import minibank.BankError
import minibank.BankError.*
import sttp.model.StatusCode

object HttpErrors:
  /** 404 for a missing resource, 400 for a request that can never succeed, 409 for a valid request that conflicts with the current state. */
  def fromDomain(error: BankError): (StatusCode, HttpError) = error match
    case AccountNotFound(id) =>
      (StatusCode.NotFound, HttpError("account_not_found", s"No account with id $id"))
    case InvalidAmount(amount) =>
      (StatusCode.BadRequest, HttpError("invalid_amount", s"Amount must be strictly positive and representable in whole cents (got $amount)"))
    case InvalidHolder =>
      (StatusCode.BadRequest, HttpError("invalid_holder", "Account holder must not be blank"))
    case SameAccountTransfer(id) =>
      (StatusCode.BadRequest, HttpError("same_account_transfer", s"Cannot transfer from account $id to itself"))
    case InsufficientFunds(id, balance, amount) =>
      (StatusCode.Conflict, HttpError("insufficient_balance", s"Account $id has a balance of $balance, not enough for $amount"))
    case NonZeroBalance(id, balance) =>
      (StatusCode.Conflict, HttpError("non_zero_balance", s"Account $id has a balance of $balance, only empty accounts can be deleted"))
