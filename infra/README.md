# Infrastructure

- `../compose.yml` starts RabbitMQ and PostgreSQL for local development.
- `postgres/init.sql` creates one database per service (`store_db`, `bank_db`, `deliveryco_db`) on first start.
  If you already had an older `postgres_data` volume, recreate it: `docker compose down -v && docker compose up -d`.
