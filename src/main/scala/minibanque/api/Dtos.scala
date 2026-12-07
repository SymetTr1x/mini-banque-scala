package minibanque.api

import java.util.UUID
import minibanque.{Compte, Transaction, TypeTransaction}
import sttp.tapir.Schema
import sttp.tapir.Schema.annotations.{description, encodedExample}
import zio.json.*

final case class CreateAccount(titulaire: String) derives Schema
object CreateAccount:
  given JsonCodec[CreateAccount] = DeriveJsonCodec.gen

final case class UpdateAccount(titulaire: String) derives Schema
object UpdateAccount:
  given JsonCodec[UpdateAccount] = DeriveJsonCodec.gen

private final val AmountRule = "Strictly positive, with at most 2 decimal places"

final case class AmountRequest(
    @description(AmountRule) @encodedExample(10.25) montant: BigDecimal
) derives Schema
object AmountRequest:
  given JsonCodec[AmountRequest] = DeriveJsonCodec.gen

final case class TransferRequest(
    source: UUID,
    destination: UUID,
    @description(AmountRule) @encodedExample(10.25) montant: BigDecimal
) derives Schema
object TransferRequest:
  given JsonCodec[TransferRequest] = DeriveJsonCodec.gen

/** `error` is a stable machine-readable code, `message` is meant for humans. */
final case class HttpError(error: String, message: String) derives Schema
object HttpError:
  given JsonCodec[HttpError] = DeriveJsonCodec.gen

/** JSON codecs and schemas for the domain models, kept here so the domain stays free of HTTP concerns. */
object DomainCodecs:
  given JsonCodec[TypeTransaction] = JsonCodec(
    JsonEncoder[String].contramap(_.toString),
    JsonDecoder[String].mapOrFail(s => TypeTransaction.values.find(_.toString == s).toRight(s"Unknown type: $s"))
  )
  given JsonCodec[Compte] = DeriveJsonCodec.gen
  given JsonCodec[Transaction] = DeriveJsonCodec.gen

  given Schema[TypeTransaction] = Schema.derivedEnumeration[TypeTransaction].defaultStringBased
  given Schema[Compte] = Schema.derived
  given Schema[Transaction] = Schema.derived
