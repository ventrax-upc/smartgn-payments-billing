# Business and provider workflows

## Business configuration

Final PEN amounts default to device 200, installation 50, Pro monthly 35 and technical reference 20, configured through DEVICE_PRICE, INSTALLATION_PRICE, PRO_PRICE and TECHNICAL_BASE_PRICE. Existing orders store their original line amounts. The final technical cost belongs to Support and can differ from the reference price. Tax rate defaults to the explicitly configured demonstration value 0.18; the total paid is not increased by the tax breakdown. Fiscal issuer configuration is separate from commercial prices.

Pro activates only after verified payment. Paid periods use calendar months in America/Lima and an exclusive ending instant. Failed or uncertain renewals do not extend paid access. UNKNOWN operations reconcile against the same provider operation; they never create a second debit. DECLINED operations stop automatic attempts; an explicit owner retry is required. Card removal disables auto-renewal and cannot discard unresolved operations.

## Contracts and local provider

POST `/api/v1/checkout/orders` takes installationId,email,firstName,lastName, an Idempotency-Key and a private caller-generated X-Checkout-Secret (at least 32 random characters). Installation state/contact are checked server-side and the amount is calculated by Payments. Order reads/sessions require the secret; UUID alone is insufficient. Browser returns cannot confirm a payment.

Local provider setup is available only with Spring's `local` profile and a service credential: register `/internal/v1/local-provider/cards` ownership evidence, then submit only its token to `/api/v1/payment-methods`. Provider results can be controlled through `/internal/v1/local-provider/results` as CONFIRMED, DECLINED or UNKNOWN. Both are persisted; PAN/CVV are not accepted. Outside local mode, initial hosted checkout uses Niubiz Sandbox when configured. External saved-card and debit operations return HTTP 503 until the corresponding merchant products are enabled and integrated.

Initial payments create durable deliveries to IAM purchase-confirmations and Installation payment-confirmations with stable event IDs. Financial confirmation survives downstream outages. Payments owns periods and `/internal/v1/accounts/{id}/entitlements`; IAM remains authoritative for current identity/session/grants. InstallationCompleted and TechnicalVisitCompleted are consumed idempotently over internal HTTP/MQTT. Support completion and CoverageCalculated contracts are integrated over authenticated HTTP, with independent optional MQTT delivery receipts.

See `docs/contracts.md` and runtime `/v3/api-docs` for public/private routes and schemas. Internal routes must never be exposed by the public gateway. Financial APIs require the current principal account; delegates cannot manage financial resources.

## Electronic invoicing

Billing stores the signed UBL 2.1 boleta, PDF representation, signed UBL 2.0 daily summary, ticket and CDR independently of payment state. Each summary covers one boleta on its Lima issue date. The local profile can select `SUNAT_MODE=local` for the tax double and `LOCAL_ACCEPTED` response. With `SUNAT_MODE=beta`, Billing sends the ZIP via `sendSummary` to `https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService` and polls its ticket via `getStatus`. Beta uses the issuer's RUC followed by `MODDATOS` and password `MODDATOS`. Mount a dedicated RSA PKCS#12 test signing key at `TAX_KEYSTORE_PATH` and set `TAX_KEY_PASSWORD` through secret configuration. Set `FISCAL_RUC`, `FISCAL_NAME`, `FISCAL_ADDRESS` and, as applicable, `FISCAL_UBIGEO` to the test issuer's data. Beta checks XML structure and allows testing without registering the signing certificate. Use it for functional tests at low volume. [SUNAT Beta restrictions](https://cpe.sunat.gob.pe/noticias/servicio-beta-para-realizar-pruebas-ubl-21) · [SUNAT programmer manual](https://cpe.sunat.gob.pe/sites/default/files/inline-files/manual_programador%20%281%29.pdf) · [Daily summary guide](https://cpe.sunat.gob.pe/sites/default/files/inline-files/GUIA_Resumen_de_Boletas_11-01-2018%20%282%29_2_0.pdf).

The test PDF includes `PRUEBA - SIN VALIDEZ TRIBUTARIA`. The purchase email uses the generated PDF as soon as it exists. Tax submission and CDR polling proceed independently of onboarding and delivery. The authenticated principal can consult the current status and download the available artifacts. `SUBMITTED` retains the ticket. `TEST_ACCEPTED`, `TEST_OBSERVED` and `TEST_REJECTED` report Beta results. Missing signing configuration leaves the document pending. Transport failures retry the same summary with backoff. SOAP document faults and CDR rejection preserve the provider description. Each prepared summary is bound to its original gateway. For older test summaries without a ticket or other conclusive provider evidence, an operator must verify the original gateway before resuming submission.

Production merchant/fiscal enablement, real certificates and customer fiscal requirements must be supplied before using this service with real transactions. No production integration is claimed by a local or beta result.

## Niubiz Sandbox for initial checkout

Payments supports a separate opt-in Niubiz Sandbox flow under Spring's
`sandbox` or `local` profile. Set `NIUBIZ_SANDBOX_ENABLED=true`,
`NIUBIZ_SANDBOX_MERCHANT`, `NIUBIZ_SANDBOX_USER` and
`NIUBIZ_SANDBOX_PASSWORD`. Payments uses `https://apisandbox.vnforappstest.com`
for security, session and authorization. Security uses `GET /api.security/v1/security`.
The sandbox is limited to initial PEN purchases.

The checkout sessions route returns a session key for Niubiz's hosted card
fields. POST the resulting transaction token to the order's
`/sandbox-authorizations` route with the private checkout secret. Payments
reserves a unique purchase number, checks the provider response against the
order amount and currency, and records approved payments through the usual
onboarding and fiscal outbox. Card numbers and CVVs stay in Niubiz's fields.
One authorization is allowed per attempt. A declined order can start a new
session with a fresh purchase number and token. An uncertain result requires
reconciliation before another purchase. This does not enable Niubiz
production, tokenization for saved cards, or recurring billing.

Card registration requires the merchant's Tokenización product and a hosted
tokenization plus server-side token query contract. First Pro payments and
Free technical visit payments need a supported authorization contract for
the merchant's registered cards. Automatic Pro renewals additionally need
recurring merchant authorization and recorded cardholder consent. Obtain the
Sandbox merchant code, API credentials and merchant-specific antifraud
fields for the selected product before enabling these flows. Existing Pro
entitlement, Free fallback, and coverage rules use the stored paid periods.
An uncertain hosted transaction retains its purchase number for operator
reconciliation. The initial checkout does not automatically settle such attempts.
[Niubiz solutions](https://desarrolladores.niubiz.com.pe/docs/getting-started) · [Niubiz Tokenización](https://desarrolladores.niubiz.com.pe/docs/tokenizaci%C3%B3n) · [Niubiz hosted tokenization for merchant-managed recurrence](https://desarrolladores.niubiz.com.pe/docs/bot%C3%B3n-de-tokenizaci%C3%B3n-web-cobro-1).

### Browser checkout in the local profile

When `LOCAL_BROWSER_CHECKOUT_ENABLED=true` and Niubiz Sandbox is disabled, the local checkout session advertises a simulator action. It requires the order's checkout secret. Payments derives the reference and amount from its own order, records the simulator result and verifies the payment and starts onboarding. The browser supplies no amount, payment result or payment-provider credentials. Without the flag the protected fixture workflow remains available in the local profile.
