# Backup and recovery

## Encrypted local backup

The PowerShell backup command creates a single authenticated, encrypted archive
containing a PostgreSQL logical dump and the configured local file-storage
directory (`.\data`, including report logos). Report PDFs, report templates,
tenant settings, and other database records are in the database dump.

Set `LABCARE_BACKUP_PASSWORD` in the current PowerShell process to a strong
passphrase of at least 16 characters, then run:

```powershell
.\scripts\backup-postgres.ps1
```

The script writes a timestamped `.lcbak` file to `.\backups`. The archive uses
AES-256-CBC encryption, PBKDF2 key derivation (600,000 iterations), and an
HMAC-SHA256 integrity check. Keep the passphrase separately; it is never
written into the archive or saved by the scripts. A lost passphrase makes the
backup unrecoverable.

## Restore to a fresh local installation

Restore will not overwrite an existing PostgreSQL database or a non-empty
storage directory. Choose a new database name and an empty file-storage path:

```powershell
.\scripts\restore-backup.ps1 `
  -BackupPath ".\backups\labcare-<timestamp>.lcbak" `
  -DatabaseName "labcare_restored" `
  -StorageDirectory ".\restored-data"
```

The target database and storage directory must be on the local PostgreSQL
container and application host respectively. Configure the restored backend to
use that database and storage directory before starting it.

## Automated restore verification

Run the restore test against a running local PostgreSQL container:

```powershell
.\scripts\test-backup-restore.ps1
```

It generates a temporary random passphrase, creates an encrypted archive,
checks that a modified archive is rejected, restores into a uniquely named
fresh database and temporary storage directory, compares key database row
counts and SHA-256 hashes of local files, and removes only those test resources.
It does not alter the source database or `.\data`.

This local test does not provide off-site retention, scheduled backups,
point-in-time recovery, monitoring, restore-time objectives, or independent
disaster-recovery certification. Production use still needs an owner-managed
passphrase lifecycle, tested retention policy, and protected off-site copies.
