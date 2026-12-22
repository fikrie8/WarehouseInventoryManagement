<div align="center">

# Automated Dual-Database Backup & Disaster Recovery Guide
**How WareHub Backs Up and Recovers PostgreSQL and MySQL Without Downtime**

</div>

---

## Table of Contents
* [1. Introduction: Why Automated Database Backups Matter](#1-introduction-why-automated-database-backups-matter)
* [2. Why use Alpine Linux as the backup program](#2-why-use-alpine-linux-as-the-backup-program)
* [3. Real-Life Analogy: The Night Archivist & The Spare Ledger](#3-real-life-analogy-the-night-archivist--the-spare-ledger)
* [Step 1: Writing `backup-databases.sh` (Step-by-Step Breakdown)](#step-1-writing-backup-databasessh-step-by-step-breakdown)
    * [1. Fail-fast safety flags & assigning variables](#1-fail-fast-safety-flags--assigning-variables)
    * [2. Creating the backup directories](#2-creating-the-backup-directories)
    * [3. Dumping & Compressing PostgreSQL (`pg_dump` + `gzip`)](#3-dumping--compressing-postgresql-pg_dump--gzip)
    * [4. Dumping & Compressing MySQL (`mysqldump` + `gzip`)](#4-dumping--compressing-mysql-mysqldump--gzip)
    * [5. Automatic 7-Day Retention Cleanup (`find ... -delete`)](#5-automatic-7-day-retention-cleanup-find---delete)
* [Step 2: Configuring the `db-backup` Sidecar in `docker-compose.yml`](#step-2-configuring-the-db-backup-sidecar-in-docker-composeyml)
* [Step 3: Writing `restore-databases.sh` (Step-by-Step Breakdown)](#step-3-writing-restore-databasessh-step-by-step-breakdown)
    * [1. Checked argument, file availability and archive integrity](#1-checked-argument-file-availability-and-archive-integrity)
    * [2. Assigning variables](#2-assigning-variables)
    * [3. Differentiate between postgres & mysql](#3-differentiate-between-postgres--mysql)
    * [4. Exit the program](#4-exit-the-program)
    * [5. Zero-Downtime Side-by-Side Mode vs. Full Overwrite Mode](#5-zero-downtime-side-by-side-mode-vs-full-overwrite-mode)
* [Step 4: Operational Runbook: How to Run a Restore](#step-4-operational-runbook-how-to-run-a-restore)

---

## 1. Introduction: Why Automated Database Backups Matter

WareHub stores business-critical records across **two separate database engines**:
* **PostgreSQL (`warehouse_db`):** Stores master inventory stock counts, inbound receipts, and outbound shipment logs.
* **MySQL (`auth_crm_db`):** Stores user accounts, hashed passwords, roles, and departments.

While Docker named volumes (`postgres_local_data` and `mysql_local_data`) keep data safe across container restarts, hardware failure, accidental `DELETE` queries, or bad migrations can still corrupt live records. WareHub solves this with a **lightweight Alpine Linux backup sidecar (`db-backup`)** that dumps, compresses, and prunes backups for both databases automatically every night at **2:00 AM (`Asia/Kuala_Lumpur`)** without adding CPU or memory load to the Spring Boot JVM.

---

## 2. Why use Alpine Linux as the backup program

Alpine Linux is an excellent choice for running a lightweight backup container in Docker, provided you avoid a few common package and compatibility pitfalls when pairing it with MySQL, PostgreSQL, and AWS tools.

Because Alpine uses musl libc instead of glibc and ash instead of bash, it keeps your backup container tiny (~15–50 MB instead of 300+ MB), which is ideal for an automated sidecar or scheduled backup runner on AWS.

### Where Alpine Shines vs. Where It Trips People Up

| Pros for Database Backups                                                                                                 | Gotchas to Watch Out For                                                                                                                                                                                                                |
|:--------------------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Tiny footprint: Uses minimal RAM and disk space on your EC2 instance.                                                     | **Version mismatches:** apk add `postgresql-client` pulls whatever `PostgreSQL` version matches that `Alpine` release—you must pin the `Alpine` tag (e.g., `alpine:3.20` or `alpine:3.21`) so `pg_dump` matches your `PostgreSQL` server major version. |
| Fast startup: Ideal for ephemeral cron containers or scheduled ECS tasks that spin up, dump, upload to S3, and exit.      | MariaDB vs. MySQL client: Alpine's mysql-client package is actually the MariaDB client. If your MySQL server uses newer authentication plugins or MySQL 8+ specific flags (like `--set-gtid-purged=OFF`), `mariadb-dump` can throw syntax or compatibility errors.                                                             |
| Official AWS CLI package: You can install aws-cli directly via apk add --no-cache aws-cli without heavy Python/pip builds.| Shell scripting (sh vs bash): Alpine uses `BusyBox` ash by default. Scripts using bash-specific syntax (`arrays`, `[[ ]]`, `set -o pipefail`) will fail unless you write POSIX-compliant `/bin/sh` or explicitly install bash.  |

---

## 3. Real-Life Analogy: The Night Archivist & The Spare Ledger

Imagine a busy warehouse maintaining two physical logbooks:
* **Book A (PostgreSQL):** Tracks every box entering and leaving the shelves.
* **Book B (MySQL):** Tracks every employee's badge and permissions.

Instead of asking the warehouse floor manager (**Spring Boot**) to pause work and photocopy both books manually, you hire a dedicated **Night Archivist (`db-backup` container)**:
1. Every night at **2:00 AM**, the archivist photocopies both books (`pg_dump` and `mysqldump`), seals them in vacuum-compressed bags (`gzip`), and labels them with the exact timestamp.
2. They store the sealed bags in an external fireproof vault on the host machine (`./backups`).
3. Any bag older than **7 days** is automatically shredded so the vault never overflows.
4. If someone accidentally spills coffee on a page during the day, you **never** shut down the warehouse floor—the archivist opens yesterday's backup on a **separate spare desk (`warehouse_db_recovery`)**, copies back only the missing lines, and clears the spare desk!

---

## Step 1: Writing `backup-databases.sh` (Step-by-Step Breakdown)

Creating the backup script : `scripts/backup-databases.sh`:

### 1. Fail-fast safety flags & assigning variables
  * Set the program termination(`euo pipefail`) if any command fails (`-e`), any variable is unset (`-u`), or any command inside a `|` pipe fails (`-o pipefail`). This guarantees a failed `pg_dump` never silently produces an empty `.sql.gz` file.
  * Set all the necessary variable to connect and run the program:
    * BACKUP_DIR: directory to save the backup file
    * RETENTION_DAYS: how many days to keep the database 
    * TIMESTAMP: timestamp for the file naming 
    * PG_HOST: Hostname for Postgres to connect 
    * PG_PORT: Port for Postgres to connect
    * PG_DB: Db name for Postgrest to connect
    * PG_USER: Username for Postgrest to use to connect
    * export PGPASSWORD: Supplies the password non-interactively so `pg_dump` never pauses for a password prompt inside cron.
    * MYSQL_HOST: Hostname for MySQL to connect
    * MYSQL_PORT: Port for MySQL to connect
    * MYSQL_DB: DB name for MySQL to connect
    * MYSQL_USER: Username for MySQL to use to connect
    * MYSQL_PASS: Password for MySQL to use to connect
  * Code example:
  ```bash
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
  ```

---

### 2. Creating the backup directories
  * Create the directory to save the backup files.
  * Code example:
  ```bash
    mkdir -p "$BACKUP_DIR/postgres" "$BACKUP_DIR/mysql"
  ```

---

### 3. Dumping & Compressing PostgreSQL (`pg_dump` + `gzip`)
  * Creates the backup of a single database for postgres—exporting its schema and data into a SQL script or archive file using command `pg_dump`.
  * Omits environment-specific role ownership and permissions so the dump can be restored cleanly onto any PostgreSQL server using `--no-owner --no-acl`.
  * Streams SQL output directly through `gzip` compression into the backup file.
  * Code example:
  ```bash
    pg_dump -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d "$PG_DB" --no-owner --no-acl \
      | gzip > "$BACKUP_DIR/postgres/${PG_DB}_${TIMESTAMP}.sql.gz"
  ```

---

### 4. Dumping & Compressing MySQL (`mysqldump` + `gzip`)
  * Creates the backup of a single database for mysql—exporting its schema and data into a SQL script or archive file using command `mysqldump`.
  * Captures a consistent point-in-time snapshot of InnoDB tables **without locking tables**, so users can continue logging in while backups run using `--single-transaction` command.
  * Use `--routines` command to include stored procedures and functions in the dump ( which is off by default, so apps that rely on them won't break on restore).
  * Use `--triggers` command to include table triggers in the output. Although it's already enabled by default in most setups, passing it mostly documents intent.
  * Use `--no-tablespaces` command to skips `CREATE TABLESPACE` and `CREATE LOGFILE GROUP` statements. It helps to prevent `Access denied; you need the PROCESS privilege` warnings on restricted database accounts.
  * Streams SQL output directly through `gzip` compression into the backup file.
  * Code example:
  ```bash
    mysqldump -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" -p"$MYSQL_PASS" \
    --single-transaction --routines --triggers --no-tablespaces "$MYSQL_DB" \
    | gzip > "$BACKUP_DIR/mysql/${MYSQL_DB}_${TIMESTAMP}.sql.gz"
  ``` 

---

### 5. Automatic 7-Day Retention Cleanup (`find ... -delete`)
  * Find the file using `find` command to look through directories.
  * Followup with `-type f` to filters the search to regular files only, ignoring folders, symbolic links, or special system files.
  * Followup with `name` to matches files based on a filename pattern.
  * Followup with `mtime` to filters files based on modification time in 24-hour periods (days). This is to find only the file that has met the retention days that you set earlier.
  * Finally, permanently removes every file that matches all the previous conditions using `-delete` command.
  * Code example:
  ```bash
    find "$BACKUP_DIR/postgres" -type f -name "*.sql.gz" -mtime +"$RETENTION_DAYS" -delete
    find "$BACKUP_DIR/mysql" -type f -name "*.sql.gz" -mtime +"$RETENTION_DAYS" -delete
  ```

---

## Step 2: Configuring the `db-backup` Sidecar in `docker-compose.yml`

Write the configuration related to db backup in the `docker-compose` file.

**Things to take note**:
  * **`mariadb-connector-c` is required on Alpine Linux so `mysqldump` can authenticate with MySQL 8.0's default `caching_sha2_password` plugin.
  * Before copying from the read-only `./scripts` and mount into `/usr/local/bin/backup-databases.sh` using the `<` and `>` command.
  * You need to remove Windows CRLF. You can do so using command `tr -d '\r'`. Windows CRLF, also known as carriage return characters (`\r`) from the script. 
  * Running `tr -d '\r' command` command will save it into a cleaned Unix-compatible version.
  * To make `'\r'` variable available, you need to put another backslash, making it turn into a double backslash (`\\`).
  * This is a special situation that happen when you write a backslash inside a double-quoted command in YAML file.
  * Change the `backup-databases.sh` as an executable file using `chmod` command.
  * You will be setting the execution of `backup-databases.sh` in a timely manners. Write the expression using Cron Schedule:
    * 0: At minute 0 (top of the hour).
    * 2: At hour 2 (2:00 AM in 24-hour format).
    * `*` : Every day of the month.
    * `*` : Every month.
    * `*` : Every day of the week.
  * Before you point the schedule entry in `/etc/crontab/root`, you need to make sure you have a file to save all the terminal display. Since `backup-databases` runs silently with no screen attached, you will need a file to capture all those logs and inspect them later if any problem occurred.
  * Use `>>` to append the log display into a file and use `>` to make sure this shell execution are written in the schedule entry.
  * Make sure to run an immediate backup on container startup to verify health,
  * keeps `crond` running in the foreground.
  * Set the crond execution to stay in the foreground and set the log to be level 2. You can do this using the command `crond -f -l 2`.
  * Code example:
    ```yaml
      db-backup:
        image: alpine:3.20
        container_name: warehub_db_backup
        depends_on:
          auth-db:
            condition: service_healthy
          warehouse-db:
            condition: service_healthy
        environment:
          - TZ=Asia/Kuala_Lumpur
          - WAREHOUSE_DB_HOST=warehouse-db
          - WAREHOUSE_DB_NAME=${WAREHOUSE_DB_NAME:-warehouse_db}
          - WAREHOUSE_DB_USERNAME=${WAREHOUSE_DB_USER:-postgres}
          - WAREHOUSE_DB_PASSWORD=${DB_ROOT_PASSWORD}
          - AUTH_DB_HOST=auth-db
          - AUTH_DB_NAME=${AUTH_DB_NAME:-auth_crm_db}
          - AUTH_DB_USERNAME=root
          - AUTH_DB_PASSWORD=${DB_ROOT_PASSWORD}
          - RETENTION_DAYS=7
        volumes:
          - ./scripts:/scripts:ro
          - ./backups:/backups
        entrypoint: >
          /bin/sh -c "
            apk add --no-cache tzdata bash postgresql16-client mysql-client mariadb-connector-c gzip &&
            tr -d '\\r' < /scripts/backup-databases.sh > /usr/local/bin/backup-databases.sh &&
            chmod +x /usr/local/bin/backup-databases.sh &&
            echo '0 2 * * * /bin/bash /usr/local/bin/backup-databases.sh >> /var/log/backup.log 2>&1' > /etc/crontabs/root &&
            /bin/bash /usr/local/bin/backup-databases.sh &&
            crond -f -l 2
          "
    ```
   * **THINGS TO REMEMBER:** Make sure `./backups/` directory is excluded in `.gitignore` so database dumps are never pushed to GitHub. 

---

## Step 3: Writing `restore-databases.sh` (Step-by-Step Breakdown)

Save in `scripts/restore-databases.sh`. It supports **two recovery modes** depending on whether the application is live:

### 1. Checked argument, file availability and archive integrity
   * Set the program termination(`-euo pipefail`) if any command fails (`-e`), any variable is unset (`-u`), or any command inside a pipe fails (`-o pipefail`).
   * Check if the script received 2 or 3 passing arguments. Use `$#` to check how many arguments are passed and use `-lt` for less than and `-gt` for greater than.
   * Set the arguments to a variable. The arguments should be in this order:
     1. $1 (DB_TYPE): Must be `postgres` or `mysql`.
     2. $2 (BACKUP_FILE): Path to the `.sql.gz` archive.
     3. $3 (CUSTOM_TARGET_DB — Optional): Name of a temporary recovery database (e.g., warehouse_db_recovery). If omitted (${3:-}), it defaults to the primary live database.
   * Check if the backup file exist using `-f` command.
   * Tests the `.sql.gz` file for corruption *before* dropping or creating any database. Use `gzip -t` command.
   * Validates the target database name to prevent malformed identifiers or SQL injection. Use `^[a-zA-Z0-9_]+$` as argument for comparison.
   * Code example:
   ```bash
      set -euo pipefail
    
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
    
      if ! gzip -t "$BACKUP_FILE" 2>/dev/null; then
        echo "Error: Backup archive '$BACKUP_FILE' is corrupted or not a valid gzip file."
        exit 1
      fi
   ```
### 2. Assigning variables
   * Set all the necessary variable to connect and run the program:
     * PG_HOST: Hostname for Postgres to connect
     * PG_PORT: Port for Postgres to connect
     * PG_PRIMARY_DB: Db name for Postgrest to connect
     * PG_USER: Username for Postgrest to use to connect
     * export PGPASSWORD: Supplies the password non-interactively so `pg_dump` never pauses for a password prompt inside cron.
     * MYSQL_HOST: Hostname for MySQL to connect
     * MYSQL_PORT: Port for MySQL to connect
     * MYSQL_PRIMARY_DB: DB name for MySQL to connect
     * MYSQL_USER: Username for MySQL to use to connect
     * MYSQL_PASS: Password for MySQL to use to connect
   * Code example:
   ```bash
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
   ```
### 3. Differentiate between postgres & mysql
   * For postgres:
     * Assign either the `target_db`(third argument) that was used as passing argument or `primary_db`(the value that was set in assigning variables) to a variable. This variable will be the `target_db`.
     * You need to verify that the `target_db` name contains only letters, numbers, and underscores—preventing accidental typos or `SQL injection` inside `DROP DATABASE` / `CREATE DATABASE` commands.
     * Then you need to check if `target_db` is actually the db name that we assign earlier. If it is the same, it means you will be doing FULL OVERWRITE MODE. Which means you will terminate the live session of that db.
     * Run the psql command with all the necessary flag:
       * `-v ON_ERROR_STOP=1`: Forces psql to abort immediately if any SQL statement fails during restore.
       * `-h`: db host
       * `-p`: db port
       * `-U`: username
       * `-d`: db name
       * `-c`: execute single line command
     * You will need to use the `-c` because you are going to send a queries to be executed.
     * If you are running `Full Overwrite Mode`, you need to run `pg_terminate_backend(pid)` to cleanly disconnect Spring Boot's active HikariCP sessions so DROP DATABASE isn't blocked by active locks.
     * Write this queries after the `-c` flag `"SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '$TARGET_DB' AND pid <> pg_backend_pid();" >/dev/null`
     * Rewrite the psql command, this time to drop if the database exist.Write this queries after the `-c` flag `"DROP DATABASE IF EXISTS \"$TARGET_DB\";"`.
     * Then, rewrite the psql command again, this time to create your target database. This time use this queries, `"CREATE DATABASE \"$TARGET_DB\";"`.
     * Finally, decompresses the .sql.gz archive in memory and streams the SQL statements directly into psql without creating temporary uncompressed files on disk. This time you don't need to use the `-c` flag when running the psql command.
     * Code example:
     ```bash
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
     ```
   * For mysql:
     * Assign either the `target_db`(third argument) that was used as passing argument or `primary_db`(the value that was set in assigning variables) to a variable. This variable will be the `target_db`.
     * You need to verify that the `target_db` name contains only letters, numbers, and underscores—preventing accidental typos or `SQL injection` inside `DROP DATABASE` / `CREATE DATABASE` commands.
     * Then you need to check if `target_db` is actually the db name that we assign earlier. If it is the same, it means you will be doing FULL OVERWRITE MODE. Which means you will terminate the live session of that db.
     * Run the mysql command with all the necessary flag:
       * `-h`: db host
       * `-P`: db port
       * `-u`: username
       * `-p`: password
       * `-e`: run an inline SQL statement
     * Write a script to drop the database if exists, create new database, and configures the database, table, or column to store full 4-byte Unicode text and sort or compare that text using standard, case-insensitive Unicode rules.
     * Finally, decompresses the .sql.gz archive in memory and streams the SQL statements directly into mysql without creating temporary uncompressed files on disk. This time you don't need to use the `-e` flag when running the mysql command.
     * Code example:
      ```bash
        case "$DB_TYPE" in   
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
     ```

### 4.Exit the program
   * Exit the program if the database is neither postgres nor mysql.
   * Code example:
   ```bash
    echo "Error: Unsupported database type '$DB_TYPE'. Use 'postgres' or 'mysql'."
    exit 1
    ;; 
   ```

---

### 5. Zero-Downtime Side-by-Side Mode vs. Full Overwrite Mode
* **Zero-Downtime Side-by-Side Mode (Pass a 3rd argument, e.g., `warehouse_db_recovery`):**
    * Restores the backup into a **separate temporary database** without disconnecting Spring Boot's active HikariCP connection pool or overwriting new records created after the backup.
    * Engineers can inspect or export only the missing rows from `warehouse_db_recovery` into live `warehouse_db`, then drop `warehouse_db_recovery`.
* **Full Overwrite Mode (Omit the 3rd argument):**
    * Used during staging resets or total disaster recovery. Terminates active sessions (`pg_terminate_backend`), drops and recreates the primary database, and restores the full snapshot.

---

## Step 4: Operational Runbook: How to Run a Restore

(Note: On Windows, run these commands in Git Bash with `MSYS_NO_PATHCONV=1` so Windows does not rewrite Linux container paths.)

   * **Scenario A:** Zero-Downtime Live Production Recovery (Recommended)
   * Use this whenever the application is live and you need to inspect or recover specific rows without interrupting users:
     1. Restore the backup into a temporary recovery database:bash
        #### **PostgreSQL side-by-side recovery**

        ```dockerfile
            MSYS_NO_PATHCONV=1 docker exec -it warehub_db_backup bash -c \
            "tr -d '\r' < /scripts/restore-databases.sh > /tmp/restore.sh && bash /tmp/restore.sh postgres /backups/postgres/<FILENAME>.sql.gz warehouse_db_recovery"
        ```

        #### MySQL side-by-side recovery

        ```dockerfile
            MSYS_NO_PATHCONV=1 docker exec -it warehub_db_backup bash -c \
            "tr -d '\r' < /scripts/restore-databases.sh > /tmp/restore.sh && bash /tmp/restore.sh mysql /backups/mysql/<FILENAME>.sql.gz auth_crm_db_recovery"
        ```

     2. Inspect or copy back only the needed rows:
        * Connect to `warehouse_db_recovery` (via psql or DBeaver), verify the recovered records, and `insert`/`update` only the missing rows into live `warehouse_db`.

        3. Delete the temporary recovery database once finished:bash
           #### Drop temporary PostgreSQL recovery database
           ```dockerfile
               MSYS_NO_PATHCONV=1 docker exec -it warehub_db_backup bash -c \
               'export PGPASSWORD="$WAREHOUSE_DB_PASSWORD"; psql -h warehouse-db -U postgres -d postgres -c "DROP DATABASE IF EXISTS warehouse_db_recovery;"'
           ```

           #### Drop temporary MySQL recovery database
           ```dockerfile
                MSYS_NO_PATHCONV=1 docker exec -it warehub_db_backup bash -c \
                'mysql -h auth-db -u root -p"$AUTH_DB_PASSWORD" -e "DROP DATABASE IF EXISTS auth_crm_db_recovery;"'
           ```

        * (If you manually updated rows in live warehouse_db, run docker exec -it inventory-redis redis-cli FLUSHALL so the UI immediately reflects the restored data.)

   * **Scenario B:** Full Disaster-Recovery Overwrite (Staging / Total Outage Only)
   * Use this only when resetting a staging environment or recovering from total data loss:
     * 1. Overwrite primary PostgreSQL database
       ```dockerfile
            MSYS_NO_PATHCONV=1 docker exec -it warehub_db_backup bash -c \
            "tr -d '\r' < /scripts/restore-databases.sh > /tmp/restore.sh && bash /tmp/restore.sh postgres /backups/postgres/<FILENAME>.sql.gz"
       ```
     * 2. Restart backend so HikariCP connection pools and Redis caches refresh cleanly
        `docker-compose restart backend`

---