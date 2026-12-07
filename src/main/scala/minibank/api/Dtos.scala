package minibank.api

import java.util.UUID
import minibank.{Account, Transaction, TransactionType}
import sttp.tapir.Schema
import sttp.tapir.Schema.annotations.{description, encodedExample}
import zio.json.*

final case class CreateAccount(holder: String) derives Schema
object CreateAccount:
  given JsonCodec[CreateAccount] = DeriveJsonCodec.gen

final case class UpdateAccount(holder: String) derives Schema
object UpdateAccount:
  given JsonCodec[UpdateAccount] = DeriveJsonCodec.gen

private final val AmountRule = "Strictly positive and representable in whole cents"

final case class AmountRequest(
    @description(AmountRule) @encodedExample(10.25) amount: BigDecimal
) derives Schema
object AmountRequest:
  given JsonCodec[AmountRequest] = DeriveJsonCodec.gen

final case class TransferRequest(
    sourceAccountId: UUID,
    destinationAccountId: UUID,
    @description(AmountRule) @encodedExample(10.25) amount: BigDecimal
) derives Schema
object TransferRequest:
  given JsonCodec[TransferRequest] = DeriveJsonCodec.gen

/** `error` is a stable machine-readable code, `message` is meant for humans. */
final case class HttpError(error: String, message: String) derives Schema
object HttpError:
  given JsonCodec[HttpError] = DeriveJsonCodec.gen

/** JSON codecs and schemas for the domain models, kept here so the domain stays free of HTTP concerns. */
object DomainCodecs:
  given JsonCodec[TransactionType] = JsonCodec(
    JsonEncoder[String].contramap(_.toString),
    JsonDecoder[String].mapOrFail(s => TransactionType.values.find(_.toString == s).toRight(s"Unknown type: $s"))
  )
  given JsonCodec[Account] = DeriveJsonCodec.gen
  given JsonCodec[Transaction] = DeriveJsonCodec.gen

  given Schema[TransactionType] = Schema.derivedEnumeration[TransactionType].defaultStringBased
  given Schema[Account] = Schema.derived
  given Schema[Transaction] = Schema.derived
