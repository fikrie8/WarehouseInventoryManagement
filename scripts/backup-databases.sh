#!/usr/bin/env bash
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/backups}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"
TIMESTAMP=$(date +"%Y-%m-%d_%H-%M-%S")

PG_HOST="${WAREHOUSE_DB_HOST:-warehouse-db}"
PG_PORT="${WAREHOUSE_DB_PORT:-5432}"
PG_DB="${WAREHOUSE_DB_NAME:-warehouse_db}"
PG_USER="${WAREHOUSE_DB_USERNAME:-postgres}"
export PGPASSWORD="${WAREHOUSE_DB_PASSWORD}"

MYSQL_HOST="${AUTH_DB_HOST:-auth-db}"
MYSQL_PORT="${AUTH_DB_PORT:-3306}"
MYSQL_DB="${AUTH_DB_NAME:-auth_crm_db}"
MYSQL_USER="${AUTH_DB_USERNAME:-root}"
MYSQL_PASS="${AUTH_DB_PASSWORD}"

mkdir -p "$BACKUP_DIR/postgres" "$BACKUP_DIR/mysql"

echo "[$TIMESTAMP] Starting PostgreSQL backup ($PG_DB)..."
pg_dump -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d "$PG_DB" --no-owner --no-acl \
  | gzip > "$BACKUP_DIR/postgres/${PG_DB}_${TIMESTAMP}.sql.gz"
echo "[$TIMESTAMP] PostgreSQL backup saved -> $BACKUP_DIR/postgres/${PG_DB}_${TIMESTAMP}.sql.gz"

echo "[$TIMESTAMP] Starting MySQL backup ($MYSQL_DB)..."
mysqldump -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" -p"$MYSQL_PASS" \
  --single-transaction --routines --triggers --no-tablespaces "$MYSQL_DB" \
  | gzip > "$BACKUP_DIR/mysql/${MYSQL_DB}_${TIMESTAMP}.sql.gz"
echo "[$TIMESTAMP] MySQL backup saved -> $BACKUP_DIR/mysql/${MYSQL_DB}_${TIMESTAMP}.sql.gz"

find "$BACKUP_DIR/postgres" -type f -name "*.sql.gz" -mtime +"$RETENTION_DAYS" -delete
find "$BACKUP_DIR/mysql" -type f -name "*.sql.gz" -mtime +"$RETENTION_DAYS" -delete

echo "[$TIMESTAMP] Backup & retention cleanup (>${RETENTION_DAYS} days) completed successfully!"
