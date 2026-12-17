param(
    [string]$ContainerName = "labreportssoftware-postgres-1",
    [string]$DatabaseName = "labcare",
    [string]$DatabaseUser = "labcare",
    [string]$StorageDirectory = ".\data",
    [string]$OutputDirectory = ".\backups"
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($env:LABCARE_BACKUP_PASSWORD) -or
    $env:LABCARE_BACKUP_PASSWORD.Length -lt 16) {
    throw "Set LABCARE_BACKUP_PASSWORD to a strong passphrase of at least 16 characters."
}
if ($ContainerName -notmatch '^[A-Za-z0-9_.-]+$' -or
    $DatabaseUser -notmatch '^[A-Za-z0-9_.-]+$' -or
    $DatabaseName -notmatch '^[A-Za-z][A-Za-z0-9_]{0,62}$') {
    throw "Container name, database user, or database name contains unsupported characters."
}

. (Join-Path $PSScriptRoot "backup-crypto.ps1")

$docker = (Get-Command docker.exe -ErrorAction Stop).Source
$storagePath = [System.IO.Path]::GetFullPath($StorageDirectory)
$outputPath = [System.IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Force -Path $outputPath | Out-Null
$workPath = Join-Path $outputPath ("labcare-backup-" + [Guid]::NewGuid().ToString("N"))
$stagingPath = Join-Path $workPath "package"
$dataPath = Join-Path $stagingPath "data"
$sqlGzipPath = Join-Path $stagingPath "database.sql.gz"
$zipPath = Join-Path $workPath "archive.zip"
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$backupPath = Join-Path $outputPath "labcare-$timestamp-$([Guid]::NewGuid().ToString('N').Substring(0,8)).lcbak"
$completed = $false

try {
    New-Item -ItemType Directory -Force -Path $dataPath | Out-Null
    if (Test-Path -LiteralPath $storagePath) {
        Get-ChildItem -LiteralPath $storagePath -Force |
            Copy-Item -Destination $dataPath -Recurse -Force
    }

    $process = New-Object System.Diagnostics.Process
    $process.StartInfo.FileName = $docker
    $process.StartInfo.Arguments = "exec $ContainerName pg_dump -U $DatabaseUser -d $DatabaseName --format=plain --no-owner --no-acl"
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.RedirectStandardOutput = $true
    if (-not $process.Start()) {
        throw "Unable to start pg_dump in container $ContainerName."
    }

    $databaseFile = [System.IO.File]::Create($sqlGzipPath)
    try {
        $gzip = New-Object System.IO.Compression.GZipStream(
            $databaseFile,
            [System.IO.Compression.CompressionMode]::Compress,
            $true
        )
        try {
            $process.StandardOutput.BaseStream.CopyTo($gzip)
        }
        finally {
            $gzip.Dispose()
        }
    }
    finally {
        $databaseFile.Dispose()
    }
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) {
        throw "pg_dump failed with exit code $($process.ExitCode)."
    }
    $process.Dispose()

    Compress-Archive -Path (Join-Path $stagingPath "*") `
        -DestinationPath $zipPath -CompressionLevel Optimal -Force
    Protect-LabcareBackup `
        -InputPath $zipPath `
        -OutputPath $backupPath `
        -Password $env:LABCARE_BACKUP_PASSWORD
    $completed = $true
    Write-Output $backupPath
}
finally {
    if (Test-Path -LiteralPath $workPath) {
        Remove-Item -LiteralPath $workPath -Recurse -Force
    }
    if (-not $completed -and (Test-Path -LiteralPath $backupPath)) {
        Remove-Item -LiteralPath $backupPath -Force
    }
}
