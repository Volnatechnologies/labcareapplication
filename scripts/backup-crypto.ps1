$script:BackupHeaderSize = 40
$script:BackupMacSize = 32

function New-LabcareBackupKeys {
    param(
        [Parameter(Mandatory = $true)][string]$Password,
        [Parameter(Mandatory = $true)][byte[]]$Salt
    )

    $deriver = New-Object System.Security.Cryptography.Rfc2898DeriveBytes(
        $Password,
        $Salt,
        600000
    )
    $material = $deriver.GetBytes(64)
    $encryptionKey = New-Object byte[] 32
    $authenticationKey = New-Object byte[] 32
    [Array]::Copy($material, 0, $encryptionKey, 0, 32)
    [Array]::Copy($material, 32, $authenticationKey, 0, 32)
    [Array]::Clear($material, 0, $material.Length)
    $deriver.Dispose()

    return @{
        EncryptionKey = $encryptionKey
        AuthenticationKey = $authenticationKey
    }
}

function Protect-LabcareBackup {
    param(
        [Parameter(Mandatory = $true)][string]$InputPath,
        [Parameter(Mandatory = $true)][string]$OutputPath,
        [Parameter(Mandatory = $true)][string]$Password
    )

    $salt = New-Object byte[] 16
    $iv = New-Object byte[] 16
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $random.GetBytes($salt)
    $random.GetBytes($iv)
    $random.Dispose()

    $magic = [System.Text.Encoding]::ASCII.GetBytes('VLCBAK01')
    $header = New-Object byte[] $script:BackupHeaderSize
    [Array]::Copy($magic, 0, $header, 0, $magic.Length)
    [Array]::Copy($salt, 0, $header, 8, $salt.Length)
    [Array]::Copy($iv, 0, $header, 24, $iv.Length)
    $keys = New-LabcareBackupKeys -Password $Password -Salt $salt
    $aes = [System.Security.Cryptography.Aes]::Create()
    $aes.Mode = [System.Security.Cryptography.CipherMode]::CBC
    $aes.Padding = [System.Security.Cryptography.PaddingMode]::PKCS7
    $aes.Key = $keys.EncryptionKey
    $aes.IV = $iv

    try {
        $output = [System.IO.File]::Create($OutputPath)
        try {
            $output.Write($header, 0, $header.Length)
            $encryptor = $aes.CreateEncryptor()
            $crypto = New-Object System.Security.Cryptography.CryptoStream(
                $output,
                $encryptor,
                [System.Security.Cryptography.CryptoStreamMode]::Write,
                $true
            )
            try {
                $input = [System.IO.File]::OpenRead($InputPath)
                try {
                    $input.CopyTo($crypto)
                }
                finally {
                    $input.Dispose()
                }
                $crypto.FlushFinalBlock()
            }
            finally {
                $crypto.Dispose()
            }
        }
        finally {
            $output.Dispose()
        }

        $hmac = [System.Security.Cryptography.HMACSHA256]::new($keys.AuthenticationKey)
        try {
            $encryptedFile = [System.IO.File]::OpenRead($OutputPath)
            try {
                $buffer = New-Object byte[] 1048576
                while (($read = $encryptedFile.Read($buffer, 0, $buffer.Length)) -gt 0) {
                    $hmac.TransformBlock($buffer, 0, $read, $buffer, 0) | Out-Null
                }
                $empty = New-Object byte[] 0
                $hmac.TransformFinalBlock($empty, 0, 0) | Out-Null
                $mac = $hmac.Hash
            }
            finally {
                $encryptedFile.Dispose()
            }

            $append = [System.IO.File]::Open(
                $OutputPath,
                [System.IO.FileMode]::Append,
                [System.IO.FileAccess]::Write
            )
            try {
                $append.Write($mac, 0, $mac.Length)
            }
            finally {
                $append.Dispose()
            }
        }
        finally {
            $hmac.Dispose()
        }
    }
    finally {
        $aes.Dispose()
        [Array]::Clear($keys.EncryptionKey, 0, $keys.EncryptionKey.Length)
        [Array]::Clear($keys.AuthenticationKey, 0, $keys.AuthenticationKey.Length)
    }
}

function Unprotect-LabcareBackup {
    param(
        [Parameter(Mandatory = $true)][string]$InputPath,
        [Parameter(Mandatory = $true)][string]$OutputPath,
        [Parameter(Mandatory = $true)][string]$Password,
        [Parameter(Mandatory = $true)][string]$TemporaryDirectory
    )

    $stream = [System.IO.File]::OpenRead($InputPath)
    try {
        if ($stream.Length -le ($script:BackupHeaderSize + $script:BackupMacSize)) {
            throw 'Backup file is truncated.'
        }

        $header = New-Object byte[] $script:BackupHeaderSize
        if ($stream.Read($header, 0, $header.Length) -ne $header.Length) {
            throw 'Backup header is incomplete.'
        }
        $magic = [System.Text.Encoding]::ASCII.GetString($header, 0, 8)
        if ($magic -ne 'VLCBAK01') {
            throw 'Unsupported or invalid backup format.'
        }

        $salt = New-Object byte[] 16
        $iv = New-Object byte[] 16
        [Array]::Copy($header, 8, $salt, 0, $salt.Length)
        [Array]::Copy($header, 24, $iv, 0, $iv.Length)
        $keys = New-LabcareBackupKeys -Password $Password -Salt $salt
        $hmac = [System.Security.Cryptography.HMACSHA256]::new($keys.AuthenticationKey)
        try {
            $hmac.TransformBlock($header, 0, $header.Length, $header, 0) | Out-Null
            $remaining = $stream.Length - $script:BackupHeaderSize - $script:BackupMacSize
            $buffer = New-Object byte[] 1048576
            while ($remaining -gt 0) {
                $read = [int][Math]::Min($buffer.Length, $remaining)
                $read = $stream.Read($buffer, 0, $read)
                if ($read -le 0) {
                    throw 'Backup ciphertext is incomplete.'
                }
                $hmac.TransformBlock($buffer, 0, $read, $buffer, 0) | Out-Null
                $remaining -= $read
            }
            $empty = New-Object byte[] 0
            $hmac.TransformFinalBlock($empty, 0, 0) | Out-Null
            $expectedMac = $hmac.Hash

            $suppliedMac = New-Object byte[] $script:BackupMacSize
            if ($stream.Read($suppliedMac, 0, $suppliedMac.Length) -ne $suppliedMac.Length) {
                throw 'Backup authentication data is incomplete.'
            }
            $difference = 0
            for ($index = 0; $index -lt $expectedMac.Length; $index++) {
                $difference = $difference -bor ($expectedMac[$index] -bxor $suppliedMac[$index])
            }
            if ($difference -ne 0) {
                throw 'Backup authentication failed; the password is incorrect or the file was changed.'
            }
        }
        finally {
            $hmac.Dispose()
        }

        $cipherPath = Join-Path $TemporaryDirectory 'backup-cipher.bin'
        $stream.Position = $script:BackupHeaderSize
        $remaining = $stream.Length - $script:BackupHeaderSize - $script:BackupMacSize
        $cipher = [System.IO.File]::Create($cipherPath)
        try {
            $buffer = New-Object byte[] 1048576
            while ($remaining -gt 0) {
                $read = [int][Math]::Min($buffer.Length, $remaining)
                $read = $stream.Read($buffer, 0, $read)
                if ($read -le 0) {
                    throw 'Backup ciphertext is incomplete.'
                }
                $cipher.Write($buffer, 0, $read)
                $remaining -= $read
            }
        }
        finally {
            $cipher.Dispose()
        }
    }
    finally {
        $stream.Dispose()
    }

    $aes = [System.Security.Cryptography.Aes]::Create()
    $aes.Mode = [System.Security.Cryptography.CipherMode]::CBC
    $aes.Padding = [System.Security.Cryptography.PaddingMode]::PKCS7
    $aes.Key = $keys.EncryptionKey
    $aes.IV = $iv
    try {
        $cipher = [System.IO.File]::OpenRead($cipherPath)
        try {
            $decryptor = $aes.CreateDecryptor()
            $crypto = New-Object System.Security.Cryptography.CryptoStream(
                $cipher,
                $decryptor,
                [System.Security.Cryptography.CryptoStreamMode]::Read
            )
            try {
                $output = [System.IO.File]::Create($OutputPath)
                try {
                    $crypto.CopyTo($output)
                }
                finally {
                    $output.Dispose()
                }
            }
            finally {
                $crypto.Dispose()
            }
        }
        finally {
            $cipher.Dispose()
        }
    }
    finally {
        $aes.Dispose()
        [Array]::Clear($keys.EncryptionKey, 0, $keys.EncryptionKey.Length)
        [Array]::Clear($keys.AuthenticationKey, 0, $keys.AuthenticationKey.Length)
    }
}
