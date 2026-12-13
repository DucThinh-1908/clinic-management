#!/bin/bash
set -e

echo "=== [Postgres Init] Tạo thêm database keycloak_db và kong ==="
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "postgres" <<-EOSQL
    SELECT 'CREATE DATABASE keycloak_db' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'keycloak_db')\gexec
    SELECT 'CREATE DATABASE kong' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'kong')\gexec
EOSQL

echo "=== [Postgres Init] Nạp schema và dữ liệu mẫu vào clinic_db ==="
if [ -f /opt/clinic-sql/init_database.sql ]; then
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "clinic_db" -f /opt/clinic-sql/init_database.sql
    echo "=== [Postgres Init] Hoàn tất nạp clinic_db! ==="
else
    echo "!!! Không tìm thấy /opt/clinic-sql/init_database.sql"
fi
