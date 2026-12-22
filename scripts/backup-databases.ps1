param(
    [string]$BackupRoot = ".\backups",
    [int]$RetentionDays = 7
)

$ErrorActionPreference = "Stop"
$Timestamp = Get-Date -Format "yyyy-MM-dd_HH-mm-ss"
$PgDir = Join-Path $BackupRoot "postgres"
$MysqlDir = Join-Path $BackupRoot "mysql"

New-Item -ItemType Directory -Force -Path $PgDir, $MysqlDir | Out-Null

Write-Host "[$Timestamp] Backing up PostgreSQL (warehouse_db) via Docker..."
$PgFile = Join-Path $PgDir "warehouse_db_$Timestamp.sql"
docker exec inventory_warehouse_db pg_dump -U postgres -d warehouse_db --no-owner --no-acl > $PgFile

Write-Host "[$Timestamp] Backing up MySQL (WarehouseInventoryManager) via Docker..."
$MysqlFile = Join-Path $MysqlDir "WarehouseInventoryManager_$Timestamp.sql"
docker exec inventory_auth_db mysqldump -u root -p"$env:AUTH_DB_PASSWORD" --single-transaction --no-tablespaces WarehouseInventoryManager > $MysqlFile

# Remove backups older than RetentionDays
Get-ChildItem -Path $PgDir, $MysqlDir -Filter "*.sql*" |
        Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-$RetentionDays) } |
        Remove-Item -Force

Write-Host "[$Timestamp] Local Docker database backups completed in $BackupRoot!" -ForegroundColor Green
