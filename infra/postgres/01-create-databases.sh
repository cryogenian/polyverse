#!/bin/sh

(
    set -eu

    psql --no-psqlrc --set=ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<'SQL'
\getenv world_password WORLD_DB_PASSWORD
\getenv economy_password ECONOMY_DB_PASSWORD

CREATE ROLE world LOGIN PASSWORD :'world_password';
CREATE ROLE economy LOGIN PASSWORD :'economy_password';

CREATE DATABASE world OWNER world;
CREATE DATABASE economy OWNER economy;

REVOKE CONNECT ON DATABASE world FROM PUBLIC;
REVOKE CONNECT ON DATABASE economy FROM PUBLIC;
SQL
)
