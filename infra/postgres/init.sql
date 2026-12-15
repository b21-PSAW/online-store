-- Runs once, on first start of an empty Postgres volume.
-- Each service owns its own database (no shared tables across services).
CREATE DATABASE store_db;
CREATE DATABASE bank_db;
CREATE DATABASE deliveryco_db;
