param(
    [string]$ContainerName = "labreportssoftware-postgres-1",
    [string]$DatabaseUser = "labcare",
    [string]$DatabaseName = "labcare",
    [string]$StorageDirectory = ".\data"
)

$ErrorActionPreference = "Stop"
$docker = (Get-Command docker.exe -ErrorAction Stop).Source
$backupScript = Join-Path $PSScriptRoot "backup-postgres.ps1"
$restoreScript = Join-Path $PSScriptRoot "restore-backup.ps1"
$testRoot = Join-Path $env:TEMP ("labcare-backup-test-" + [Guid]::NewGuid().ToString("N"))
$backupDirectory = Join-Path $testRoot "backup"
$restoredStorage = Join-Path $testRoot "restored-data"
$restoreDatabase = "labcare_restore_test_" + [Guid]::NewGuid().ToString("N").Substring(0, 12)
$passwordBytes = New-Object byte[] 48
$random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$random.GetBytes($passwordBytes)
$random.Dispose()
$previousPassword = $env:LABCARE_BACKUP_PASSWORD
$env:LABCARE_BACKUP_PASSWORD = [Convert]::ToBase64String($passwordBytes)
[Array]::Clear($passwordBytes, 0, $passwordBytes.Length)

function Get-DatabaseCounts {
    param([string]$TargetDatabase)

    $query = "SELECT (SELECT count(*) FROM tenants)||':'||(SELECT count(*) FROM patients)||':'||(SELECT count(*) FROM tests)||':'||(SELECT count(*) FROM test_orders)||':'||(SELECT count(*) FROM medical_reports WHERE pdf_data IS NOT NULL)||':'||(SELECT count(*) FROM report_templates);"
    $counts = & $docker exec $ContainerName psql -U $DatabaseUser -d $TargetDatabase -tAc $query
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to query restored database $TargetDatabase."
    }
    return ($counts | Out-String).Trim()
}

try {
    New-Item -ItemType Directory -Force -Path $testRoot | Out-Null
    $sourceCounts = Get-DatabaseCounts -TargetDatabase $DatabaseName
    $backupOutput = & $backupScript `
        -ContainerName $ContainerName `
        -DatabaseName $DatabaseName `
        -DatabaseUser $DatabaseUser `
        -StorageDirectory $StorageDirectory `
        -OutputDirectory $backupDirectory
    $backupPath = ($backupOutput | Select-Object -Last 1).ToString()
    if (-not (Test-Path -LiteralPath $backupPath -PathType Leaf)) {
        throw "Backup script did not create an encrypted archive."
    }
    $signature = [System.IO.File]::Open($backupPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
    try {
        $signature.Position = $signature.Length - 1
        $lastByte = $signature.ReadByte()
        $signature.Position = $signature.Length - 1
        $signature.WriteByte([byte]($lastByte -bxor 1))
    }
    finally {
        $signature.Dispose()
    }

    $tamperRejected = $false
    try {
        & $restoreScript `
            -BackupPath $backupPath `
            -ContainerName $ContainerName `
            -DatabaseUser $DatabaseUser `
            -DatabaseName ($restoreDatabase + "_bad") `
            -StorageDirectory (Join-Path $testRoot "tampered-storage")
    }
    catch {
        $tamperRejected = $true
    }
    if (-not $tamperRejected) {
        throw "Restore accepted an archive whose authentication tag had been changed."
    }

    $signature = [System.IO.File]::Open($backupPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
    try {
        $signature.Position = $signature.Length - 1
        $lastByte = $signature.ReadByte()
        $signature.Position = $signature.Length - 1
        $signature.WriteByte([byte]($lastByte -bxor 1))
    }
    finally {
        $signature.Dispose()
    }

    & $restoreScript `
        -BackupPath $backupPath `
        -ContainerName $ContainerName `
        -DatabaseUser $DatabaseUser `
        -DatabaseName $restoreDatabase `
        -StorageDirectory $restoredStorage
    $restoredCounts = Get-DatabaseCounts -TargetDatabase $restoreDatabase
    if ($sourceCounts -ne $restoredCounts) {
        throw "Restored database counts differ. Source: $sourceCounts; restored: $restoredCounts."
    }

    $sourceFiles = @{}
    $sourcePath = [System.IO.Path]::GetFullPath($StorageDirectory)
    if (Test-Path -LiteralPath $sourcePath) {
        Get-ChildItem -LiteralPath $sourcePath -Recurse -File -Force | ForEach-Object {
            $relative = $_.FullName.Substring($sourcePath.Length).TrimStart([char[]]@('\', '/'))
            $sourceFiles[$relative] = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash
        }
    }
    $restoredFiles = @{}
    Get-ChildItem -LiteralPath $restoredStorage -Recurse -File -Force | ForEach-Object {
        $relative = $_.FullName.Substring($restoredStorage.Length).TrimStart([char[]]@('\', '/'))
        $restoredFiles[$relative] = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash
    }
    if ($sourceFiles.Count -ne $restoredFiles.Count) {
        throw "Restored file count differs. Source: $($sourceFiles.Count); restored: $($restoredFiles.Count)."
    }
    foreach ($relative in $sourceFiles.Keys) {
        if (-not $restoredFiles.ContainsKey($relative) -or
            $sourceFiles[$relative] -ne $restoredFiles[$relative]) {
            throw "Restored file differs: $relative"
        }
    }

    Write-Output "Backup authentication, PostgreSQL restore, PDF/template row counts, and local-file hashes verified."
}
finally {
    $databaseExists = & $docker exec $ContainerName psql `
        -U $DatabaseUser -d postgres -tAc `
        "SELECT 1 FROM pg_database WHERE datname='$restoreDatabase'"
    if ($LASTEXITCODE -eq 0 -and ($databaseExists | Out-String).Trim() -eq "1") {
        & $docker exec $ContainerName dropdb -U $DatabaseUser $restoreDatabase
    }
    if (Test-Path -LiteralPath $testRoot) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
    $env:LABCARE_BACKUP_PASSWORD = $previousPassword
}
