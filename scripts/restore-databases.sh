#!/usr/bin/env bash
set -euo pipefail

# Usage:
#   Zero-downtime side-by-side recovery (safe for live production):
#     ./scripts/restore-databases.sh postgres /backups/postgres/warehouse_db_2026-12-20_08-25-11.sql.gz warehouse_db_recovery
#     ./scripts/restore-databases.sh mysql /backups/mysql/auth_crm_db_2026-12-20_08-25-11.sql.gz auth_crm_db_recovery
#
#   Full disaster-recovery overwrite (replaces primary database):
#     ./scripts/restore-databases.sh postgres /backups/postgres/warehouse_db_2026-12-20_08-25-11.sql.gz
#     ./scripts/restore-databases.sh mysql /backups/mysql/auth_crm_db_2026-12-20_08-25-11.sql.gz

if [ "$#" -lt 2 ] || [ "$#" -gt 3 ]; then
  echo "Usage: $0 <postgres|mysql> <path_to_backup.sql.gz> [target_db_name]"
  exit 1
fi

DB_TYPE="$1"
BACKUP_FILE="$2"
CUSTOM_TARGET_DB="${3:-}"

if [ ! -f "$BACKUP_FILE" ]; then
  echo "Error: Backup file '$BACKUP_FILE' not found."
  exit 1
fi

# Verify archive integrity before touching any database
if ! gzip -t "$BACKUP_FILE" 2>/dev/null; then
  echo "Error: Backup archive '$BACKUP_FILE' is corrupted or not a valid gzip file."
  exit 1
fi

PG_HOST="${WAREHOUSE_DB_HOST:-warehouse-db}"
PG_PORT="${WAREHOUSE_DB_PORT:-5432}"
PG_PRIMARY_DB="${WAREHOUSE_DB_NAME:-warehouse_db}"
PG_USER="${WAREHOUSE_DB_USERNAME:-postgres}"
export PGPASSWORD="${WAREHOUSE_DB_PASSWORD:-}"

MYSQL_HOST="${AUTH_DB_HOST:-auth-db}"
MYSQL_PORT="${AUTH_DB_PORT:-3306}"
MYSQL_PRIMARY_DB="${AUTH_DB_NAME:-auth_crm_db}"
MYSQL_USER="${AUTH_DB_USERNAME:-root}"
MYSQL_PASS="${AUTH_DB_PASSWORD:-}"

case "$DB_TYPE" in
  postgres)
    TARGET_DB="${CUSTOM_TARGET_DB:-$PG_PRIMARY_DB}"

    # Validate identifier to prevent SQL injection
    if [[ ! "$TARGET_DB" =~ ^[a-zA-Z0-9_]+$ ]]; then
      echo "Error: Invalid PostgreSQL database name '$TARGET_DB'."
      exit 1
    fi

    if [ "$TARGET_DB" = "$PG_PRIMARY_DB" ]; then
      echo "WARNING: Full overwrite mode selected for primary PostgreSQL database '$TARGET_DB'."
      echo "Terminating active sessions on '$TARGET_DB'..."
      psql -v ON_ERROR_STOP=1 -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d postgres -c \
        "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '$TARGET_DB' AND pid <> pg_backend_pid();" >/dev/null
    else
      echo "Zero-downtime recovery mode: restoring into side-by-side database '$TARGET_DB' (live '$PG_PRIMARY_DB' untouched)..."
    fi

    psql -v ON_ERROR_STOP=1 -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d postgres -c "DROP DATABASE IF EXISTS \"$TARGET_DB\";"
    psql -v ON_ERROR_STOP=1 -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d postgres -c "CREATE DATABASE \"$TARGET_DB\";"
    gunzip -c "$BACKUP_FILE" | psql -v ON_ERROR_STOP=1 -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d "$TARGET_DB" >/dev/null

    echo "PostgreSQL restore into '$TARGET_DB' completed successfully!"
    if [ "$TARGET_DB" = "$PG_PRIMARY_DB" ]; then
      echo "Reminder: Restart backend or flush Redis cache ('redis-cli FLUSHALL') so stale cached reads are cleared."
    fi
    ;;

  mysql)
    TARGET_DB="${CUSTOM_TARGET_DB:-$MYSQL_PRIMARY_DB}"

    # Validate identifier to prevent SQL injection
    if [[ ! "$TARGET_DB" =~ ^[a-zA-Z0-9_]+$ ]]; then
      echo "Error: Invalid MySQL database name '$TARGET_DB'."
      exit 1
    fi

    if [ "$TARGET_DB" = "$MYSQL_PRIMARY_DB" ]; then
      echo "WARNING: Full overwrite mode selected for primary MySQL database '$TARGET_DB'."
    else
      echo "Zero-downtime recovery mode: restoring into side-by-side database '$TARGET_DB' (live '$MYSQL_PRIMARY_DB' untouched)..."
    fi

    mysql -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" -p"$MYSQL_PASS" \
      -e "DROP DATABASE IF EXISTS \`$TARGET_DB\`; CREATE DATABASE \`$TARGET_DB\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
    gunzip -c "$BACKUP_FILE" | mysql -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" -p"$MYSQL_PASS" "$TARGET_DB"

    echo "MySQL restore into '$TARGET_DB' completed successfully!"
    ;;

  *)
    echo "Error: Unsupported database type '$DB_TYPE'. Use 'postgres' or 'mysql'."
    exit 1
    ;;
esac
