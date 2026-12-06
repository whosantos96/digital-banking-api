# Digital Banking API

A Java 21 / Spring Boot sandbox for transferring fictional BRL balances between synthetic accounts. It demonstrates transactional consistency, idempotency and auditability in PostgreSQL with a standalone H2 demo.

```sh
mvn clean verify
mvn spring-boot:run
```

For PostgreSQL, set a local `BANK_DB_PASSWORD` environment variable and run `docker compose up --build`. The database volume keeps balances and transfer history across restarts. The API binds to http://127.0.0.1:8081.

```sh
curl http://127.0.0.1:8081/api/accounts
curl -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-payment-1' \
  -d '{"sourceId":"00000000-0000-0000-0000-000000000001","destinationId":"00000000-0000-0000-0000-000000000002","amountCents":1250}' \
  http://127.0.0.1:8081/api/transfers
curl http://127.0.0.1:8081/api/accounts/00000000-0000-0000-0000-000000000001/transfers
```

## Design

- Amounts use integer centavos. Two row locks acquired in stable order protect the debit and credit. Both balances and transfer history commit together.
- The idempotency key is scoped to the source account. A matching retry returns the original transfer. Key conflicts and insufficient funds return 409.
- The history endpoint returns the 50 latest transfers for a known account. Input errors return 400 and unknown accounts return 404.
- The local demo trusts its caller and is intended for loopback use. Balances, account identifiers and transactions are synthetic.

The test suite covers validation, idempotency, concurrent spending and conservation of funds. To test a dedicated PostgreSQL database, set `BANK_DB_URL`, `BANK_DB_USER`, `BANK_DB_PASSWORD` and `SPRING_PROFILES_ACTIVE=postgres`, then run `mvn verify`. Tests reset demo balances and transfer history. Use a disposable database.
