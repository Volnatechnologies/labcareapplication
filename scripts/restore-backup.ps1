param(
    [Parameter(Mandatory = $true)][string]$BackupPath,
    [string]$ContainerName = "labreportssoftware-postgres-1",
    [string]$DatabaseUser = "labcare",
    [string]$DatabaseName,
    [string]$StorageDirectory
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($env:LABCARE_BACKUP_PASSWORD) -or
    $env:LABCARE_BACKUP_PASSWORD.Length -lt 16) {
    throw "Set LABCARE_BACKUP_PASSWORD to the passphrase used to encrypt this backup."
}
if ($ContainerName -notmatch '^[A-Za-z0-9_.-]+$' -or
    $DatabaseUser -notmatch '^[A-Za-z0-9_.-]+$') {
    throw "Container name or database user contains unsupported characters."
}
if ([string]::IsNullOrWhiteSpace($DatabaseName)) {
    $DatabaseName = "labcare_restore_" + (Get-Date -Format "yyyyMMddHHmmss")
}
if ($DatabaseName -notmatch '^[A-Za-z][A-Za-z0-9_]{0,62}$') {
    throw "Database name contains unsupported characters."
}
if ([string]::IsNullOrWhiteSpace($StorageDirectory)) {
    $StorageDirectory = ".\restored-data"
}

. (Join-Path $PSScriptRoot "backup-crypto.ps1")

$docker = (Get-Command docker.exe -ErrorAction Stop).Source
$backup = (Resolve-Path -LiteralPath $BackupPath).Path
$storagePath = [System.IO.Path]::GetFullPath($StorageDirectory)
if (Test-Path -LiteralPath $storagePath) {
    $existingFiles = @(Get-ChildItem -LiteralPath $storagePath -Force)
    if ($existingFiles.Count -gt 0) {
        throw "Restore storage directory must be empty: $storagePath"
    }
}

$existingDatabase = & $docker exec $ContainerName psql `
    -U $DatabaseUser -d postgres -tAc `
    "SELECT 1 FROM pg_database WHERE datname='$DatabaseName'"
if ($LASTEXITCODE -ne 0) {
    throw "Unable to check whether restore database $DatabaseName exists."
}
if (($existingDatabase | Out-String).Trim() -eq "1") {
    throw "Restore database already exists; choose a fresh database name. Existing databases are never overwritten."
}

$workPath = Join-Path $env:TEMP ("labcare-restore-" + [Guid]::NewGuid().ToString("N"))
$archivePath = Join-Path $workPath "archive.zip"
$payloadPath = Join-Path $workPath "payload"
$sqlPath = Join-Path $payloadPath "database.sql.gz"
$dataPath = Join-Path $payloadPath "data"
New-Item -ItemType Directory -Force -Path $workPath, $payloadPath | Out-Null

try {
    Unprotect-LabcareBackup `
        -InputPath $backup `
        -OutputPath $archivePath `
        -Password $env:LABCARE_BACKUP_PASSWORD `
        -TemporaryDirectory $workPath
    Expand-Archive -LiteralPath $archivePath -DestinationPath $payloadPath
    if (-not (Test-Path -LiteralPath $sqlPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $dataPath -PathType Container)) {
        throw "Backup is missing its database dump or local file storage."
    }

    & $docker exec $ContainerName createdb -U $DatabaseUser $DatabaseName
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to create the fresh restore database $DatabaseName."
    }

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo.FileName = $docker
    $process.StartInfo.Arguments = "exec -i $ContainerName psql -X -q -v ON_ERROR_STOP=1 -U $DatabaseUser -d $DatabaseName"
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.RedirectStandardInput = $true
    if (-not $process.Start()) {
        throw "Unable to start psql for database $DatabaseName."
    }

    $databaseFile = [System.IO.File]::OpenRead($sqlPath)
    try {
        $gzip = New-Object System.IO.Compression.GZipStream(
            $databaseFile,
            [System.IO.Compression.CompressionMode]::Decompress
        )
        try {
            $gzip.CopyTo($process.StandardInput.BaseStream)
        }
        finally {
            $gzip.Dispose()
        }
    }
    finally {
        $databaseFile.Dispose()
        $process.StandardInput.Close()
    }
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) {
        throw "PostgreSQL restore failed with exit code $($process.ExitCode). Database $DatabaseName was left in place for inspection."
    }
    $process.Dispose()

    New-Item -ItemType Directory -Force -Path $storagePath | Out-Null
    Get-ChildItem -LiteralPath $dataPath -Force |
        Copy-Item -Destination $storagePath -Recurse -Force
    Write-Output "Restored database '$DatabaseName' and local files to '$storagePath'."
}
finally {
    if (Test-Path -LiteralPath $workPath) {
        Remove-Item -LiteralPath $workPath -Recurse -Force
    }
}
