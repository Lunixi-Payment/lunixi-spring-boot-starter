# Changelog

## 2.1.3 — 2026-12-03

- Built on Java SDK 2.3.1 (same library as 2.3.0; `tools/sdk-source.json` pins its public commit and archive checksum). 2.1.2 was tagged but not published to Maven Central: the publish workflow's upload request had no `User-Agent`, and Cloudflare in front of the Central Portal answers such requests with HTTP 403. The upload now sends one.

## 2.1.2 — 2026-12-03

- Same features as 2.1.1, which was tagged but not published to Maven Central: its CI artifact check still expected only `LunixiAutoConfiguration` in `AutoConfiguration.imports` and rejected the wallet customer-session auto-configuration added in 2.1.0. The check now expects both entries.

## 2.1.1 — 2026-12-03

- Same features as 2.1.0, which was tagged but not published to Maven Central: its CI could not fetch the SDK because the reviewed SDK source pin still pointed at Java SDK 2.0.1. The pin (`tools/sdk-source.json`) now names the public Java SDK 2.3.0 commit and its archive checksum.

## 2.1.0 — 2026-12-03

- Built on Java SDK 2.3.0 (`lunixiSdkVersion`; not released yet, so `tools/sdk-source.json` still pins 2.0.1 and the source bootstrap fails until the SDK is published and the pin is reviewed). The gateway routes are not live yet.
- Wallet customer sessions, opt-in with `lunixi.wallet.customer-session.enabled=true` (`LunixiWalletCustomerSessionAutoConfiguration`): `CacheWalletCustomerTokenStore` (the SDK's `WalletCustomerTokenStore` on a cache of the application's `CacheManager`, AES-256-GCM via `AesGcmWalletCustomerRecordCipher` with the customer-key hash as associated data, keyed by the customer key's SHA-256, evicted after the refresh token expires), `WalletCustomerSessionLock` SPI with the in-JVM `StripedWalletCustomerSessionLock` (declare a distributed one for several instances), `WalletClientInstanceId` (configured, or a random id created once in a file; never derived from the domain) and `WalletCustomers` (`target()`, `startRequest()`, `clientLabel()`, `sessions()`, `portal(customerKey)`). Every bean backs off to an application bean. Properties `lunixi.wallet.customer-session.*`: `enabled`, `client-instance-id`, `client-instance-id-file`, `client-label`, `refresh-skew` (30 s), `cache-name`, `encryption-key`, `lock-stripes` (64). No endpoints are added.

## 2.0.0 — 2026-11-21

- **Breaking:** built on Java SDK 2.0.1. Payment requests require the order details (buyer, billing address, at least one basket item; shipping address for a `PHYSICAL` item): `CommerceService.start` refuses an `OrderSnapshot` without them (`withOrderDetails(...)`), and the SDK's payment calls on the injected `LunixiClient` check them before sending. See the Java SDK 2.0.0 changelog.
- The sample stores the order details with each native order and passes them in its snapshot.
- The source bootstrap accepts a reviewed SDK pin of any major release; the pin moves to the Java SDK 2.0.1 public commit and archive checksum.

## 1.1.0 — 2026-11-15

- Built on Java SDK 1.5.1: every product client in that release (payment methods, bank transfer, payment links, physical POS, wallet, bank accounts, sanction, insurance, subscriptions, KYC, identity, marketplace) is available from the injected `LunixiClient`.
- The source bootstrap accepts any reviewed Java SDK 1.x pin; the pin moves to the Java SDK 1.5.1 public commit and archive checksum.

## 1.0.1 — 2026-11-01

- Align the native sample test with string amounts and encode the forged-callback query correctly, preserving its rejection assertions.
- Keep the Java SDK 1.0.1 pin and update public installation guidance.

## 1.0.0 — 2026-11-01

- Breaking: public money request/response fields require canonical minor-unit strings; JSON numbers are rejected.
- Exact signed 64-bit fiat arithmetic and currency-aware decimal text conversion preserve values above JavaScript’s safe-integer limit.
- See [MIGRATION-1.0.md](MIGRATION-1.0.md) before upgrading.


## 0.1.2

- Use Java SDK 0.2.1 hosted URL contract. New MVC installations default to embedded merchant-site checkout; retained explicit hosted orders keep their original choice.
- Redirect only to backend paymentPageUrl and show review when unavailable; never infer a URL or rotate an attempt. URL and token stay encrypted in the shared ledger.

## 0.1.1

- Add Maven Central developer/SCM metadata and an existing-GPG-agent signing publication with clean repository-layout bundle tasks.
- Derive artifact verification from the release version instead of a hard-coded coordinate.
- No runtime payment, ledger or webhook behavior changed; earlier functional CI acceptance remains the baseline, with this release rebuilt and checked as a publication metadata patch.

## 0.1.0

- Spring Boot 4.1.2 / Java 17+ auto-configuration for Java SDK 0.2.0, approved HTTPS gateway origins, native token-store/transport injection and strict merchant webhook adaptation.
- Explicitly enabled JDBC ledger with native transaction/connection enforcement, row locks, persistent event ID/body-hash collision protection and rollback-safe application callbacks. Bean creation never installs schema.
- Independent storage-key configuration and optional shared CommerceService; no automatic HTTP routes or durable capture/refund/void orchestration.
- Checksum-pinned public SDK source bootstrap, full-cache validation, standalone source build, artifact/POM checks, static analysis, source secret scans and dependency audit.
- Runnable MVC checkout example under samples/spring-boot with its own native auth/CSRF/order lifecycle and verification suite.
- Security audit pins the test-only MariaDB Connector/J to 3.5.11; affected BOM driver 3.5.10 is not used in native acceptance.
