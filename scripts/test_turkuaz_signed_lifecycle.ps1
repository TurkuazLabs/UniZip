# Dosya Yolu: REPO_ROOT/scripts/test_turkuaz_signed_lifecycle.ps1
# Amac: Izole CMS imzali iki sentetik UniZip paketinin yasam dongusunu dogrulamak
# Modul - PowerShell Tool
# Version: 0.1.2
# Aciklama: Gercek CLI, test-only key, wrong pin, update, repair, rollback, uninstall
# Bagimli Oldugu Katman: Tool | Config

[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$InstallerCli,
    [Parameter(Mandatory = $true)][string]$PayloadDirectory,
    [Parameter(Mandatory = $true)][string]$WorkDirectory,
    [Parameter(Mandatory = $true)][string]$EvidencePath
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$cli = (Resolve-Path -LiteralPath $InstallerCli).Path
$payload = (Resolve-Path -LiteralPath $PayloadDirectory).Path
$work = [System.IO.Path]::GetFullPath($WorkDirectory)
$evidence = [System.IO.Path]::GetFullPath($EvidencePath)
if ((Test-Path -LiteralPath $work) -or (Test-Path -LiteralPath $evidence)) {
    throw 'Signed lifecycle test requires fresh work and evidence paths.'
}
[void][System.IO.Directory]::CreateDirectory($work)
$id = 'unizip-lifecycle-test'
$target = Join-Path $work 'target'
$data = Join-Path $work 'state-root'
$trust = Join-Path $work 'test-trust.yml'
$badTrust = Join-Path $work 'wrong-pin.yml'
$markerName = 'lifecycle-test-version.txt'
$oldVersion = '0.3.1'
$newVersion = '0.3.2'
$launcherName = 'UniZip.exe'
$launcherHash = (Get-FileHash -LiteralPath (Join-Path $payload $launcherName) -Algorithm SHA256).Hash
$jarHash = (Get-FileHash -LiteralPath (Join-Path $payload 'app\UniZip.jar') -Algorithm SHA256).Hash
$checks = [ordered]@{}
$rsa = $null
$cert = $null

function Invoke-Installer {
    param([string[]]$Arguments, [int]$ExpectedExit = 0)
    $lines = @(& $cli @Arguments 2>&1)
    $exitCode = $LASTEXITCODE
    $detail = ($lines | ForEach-Object { $_.ToString() }) -join [Environment]::NewLine
    if ($exitCode -ne $ExpectedExit) {
        throw "Installer $($Arguments[0]) returned $exitCode; expected $ExpectedExit. $detail"
    }
    Write-Host $detail
    return $detail
}

function New-TestBundle {
    param([string]$Version, [bool]$AllowRollback)
    $root = Join-Path $work "payload-$Version"
    Copy-Item -LiteralPath $payload -Destination $root -Recurse
    $marker = Join-Path $root $markerName
    if (Test-Path -LiteralPath $marker) { throw 'Test marker already exists in source.' }
    [System.IO.File]::WriteAllText($marker, $Version, [System.Text.Encoding]::ASCII)
    $package = Join-Path $work "$Version.tzpkg"
    $manifest = Join-Path $work "$Version.yml"
    $signature = Join-Path $work "$Version.p7s"
    $bundle = Join-Path $work "$Version.tzsetup"
    [void](Invoke-Installer -Arguments @('build-package', '--package-id', $id, '--version', $Version,
        '--source', $root, '--output', $package, '--executable', $launcherName))
    [void](Invoke-Installer -Arguments @('describe-package', '--package-id', $id, '--version', $Version,
        '--channel', 'beta', '--package', $package, '--uri', "https://example.invalid/$Version.tzpkg",
        '--target', $target, '--output', $manifest))
    if ($AllowRollback) {
        $draft = [System.IO.File]::ReadAllText($manifest)
        if ([regex]::Matches($draft, '(?m)^  supported: false$').Count -ne 1) {
            throw 'Unexpected rollback manifest policy.'
        }
        [System.IO.File]::WriteAllText($manifest,
            ($draft -replace '(?m)^  supported: false$', '  supported: true'),
            [System.Text.UTF8Encoding]::new($false))
    }
    $content = [System.Security.Cryptography.Pkcs.ContentInfo]::new([System.IO.File]::ReadAllBytes($manifest))
    $cms = [System.Security.Cryptography.Pkcs.SignedCms]::new($content, $true)
    $signer = [System.Security.Cryptography.Pkcs.CmsSigner]::new(
        [System.Security.Cryptography.Pkcs.SubjectIdentifierType]::IssuerAndSerialNumber, $cert)
    $signer.IncludeOption = [System.Security.Cryptography.X509Certificates.X509IncludeOption]::EndCertOnly
    $signer.DigestAlgorithm = [System.Security.Cryptography.Oid]::new('2.16.840.1.101.3.4.2.1')
    $cms.ComputeSignature($signer, $true)
    [System.IO.File]::WriteAllBytes($signature, $cms.Encode())
    [void](Invoke-Installer -Arguments @('build-setup-bundle', '--package-id', $id, '--manifest', $manifest,
        '--signature', $signature, '--trust-store', $trust, '--package', $package, '--output', $bundle))
    return $bundle
}

function Invoke-BundleOperation {
    param([string]$Bundle, [string]$Operation, [string]$Policy = $trust, [int]$ExpectedExit = 0)
    return Invoke-Installer -Arguments @('install-bundle', '--package-id', $id, '--bundle', $Bundle,
        '--trust-store', $Policy, '--target', $target, '--data-root', $data,
        '--operation', $Operation) -ExpectedExit $ExpectedExit
}

function Get-VerifiedDeployment {
    param([string]$Version)
    $result = Invoke-Installer -Arguments @('verify', '--package-id', $id, '--target', $target, '--data-root', $data)
    if ($result -notmatch ('version=' + [regex]::Escape($Version) + '\s')) {
        throw "Expected verified active version $Version."
    }
    $packageRoot = Join-Path (Join-Path $target '.turkuaz-installer') $id
    $active = Get-Content -LiteralPath (Join-Path $packageRoot 'active.json') -Raw | ConvertFrom-Json
    if ($active.packageId -cne $id -or $active.version -cne $Version) {
        throw 'Active deployment metadata disagrees with verification.'
    }
    $key = $active.directoryKey
    if ([string]::IsNullOrWhiteSpace($key)) { $key = $active.version }
    if ($key -notmatch '^(?:[0-9]+\.[0-9]+\.[0-9]+|repair-[0-9a-f-]+)$') {
        throw 'Unexpected deployment directory key.'
    }
    $directory = Join-Path (Join-Path $packageRoot 'versions') $key
    if ([System.IO.File]::ReadAllText((Join-Path $directory $markerName)) -cne $Version -or
        (Get-FileHash -LiteralPath (Join-Path $directory $launcherName) -Algorithm SHA256).Hash -cne $launcherHash -or
        (Get-FileHash -LiteralPath (Join-Path $directory 'app\UniZip.jar') -Algorithm SHA256).Hash -cne $jarHash) {
        throw 'Verified payload does not match source launcher, JAR or version marker.'
    }
    return $directory
}

try {
    Add-Type -AssemblyName System.Security.Cryptography.Pkcs
    # In-memory key only; no CurrentUser/LocalMachine certificate store mutation.
    $rsa = [System.Security.Cryptography.RSA]::Create(2048)
    $subject = 'CN=UniZip Lifecycle CI Test Only'
    $request = [System.Security.Cryptography.X509Certificates.CertificateRequest]::new(
        $subject, $rsa, [System.Security.Cryptography.HashAlgorithmName]::SHA256,
        [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
    $now = [DateTimeOffset]::UtcNow
    $cert = $request.CreateSelfSigned($now.AddMinutes(-5), $now.AddDays(1))
    $pin = [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData($cert.RawData)).ToLowerInvariant()
    $policy = @"
schema_version: 1
packages:
  - id: $id
    publisher_subject: '$subject'
    certificate_sha256: '$pin'
"@
    [System.IO.File]::WriteAllText($trust, $policy, [System.Text.UTF8Encoding]::new($false))
    $wrongPin = '0' * 64
    if ($pin -ceq $wrongPin) { $wrongPin = '1' * 64 }
    [System.IO.File]::WriteAllText($badTrust, $policy.Replace($pin, $wrongPin),
        [System.Text.UTF8Encoding]::new($false))
    $first = New-TestBundle -Version $oldVersion -AllowRollback $false
    $second = New-TestBundle -Version $newVersion -AllowRollback $true

    $denial = Invoke-BundleOperation -Bundle $first -Operation install -Policy $badTrust -ExpectedExit 1
    if ($denial -notmatch '(?i)certificate SHA-256 pin does not match' -or
        (Test-Path -LiteralPath (Join-Path $target '.turkuaz-installer'))) {
        throw 'Wrong certificate pin was not rejected before activation.'
    }
    $checks.wrong_pin_rejected = $true

    [void](Invoke-BundleOperation -Bundle $first -Operation install)
    $original = Get-VerifiedDeployment -Version $oldVersion
    $checks.install_verified = $true
    $applicationData = Join-Path $target 'userdata'

    # Persistent fixture is outside the immutable deployment root.
    $userFile = Join-Path $target 'userdata\personal-note.txt'
    [void][System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($userFile))
    [System.IO.File]::WriteAllText($userFile, 'synthetic persistent user data', [System.Text.Encoding]::ASCII)
    $userHash = (Get-FileHash -LiteralPath $userFile -Algorithm SHA256).Hash
    function Assert-UserFile {
        if ((Get-FileHash -LiteralPath $userFile -Algorithm SHA256).Hash -cne $userHash) {
            throw 'Persistent fixture modified.'
        }
    }

    # Run real packaged launchers from their immutable directories while sharing
    # only an explicitly configured, external application data directory.
    function Invoke-PersistentLauncher {
        param([string]$Directory, [string]$Label)
        $input = Join-Path $work ("launcher-" + $Label + ".txt")
        $output = [System.IO.Path]::ChangeExtension($input, '.zip')
        $history = Join-Path $applicationData 'history.log'
        $before = if (Test-Path -LiteralPath $history) {
            (Get-Item -LiteralPath $history).Length
        } else { 0 }
        [System.IO.File]::WriteAllText($input, $Label, [System.Text.Encoding]::ASCII)
        $start = [System.Diagnostics.ProcessStartInfo]::new()
        $start.FileName = Join-Path $Directory $launcherName
        $start.WorkingDirectory = $Directory
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.Environment['UNIZIP_USER_DATA_DIR'] = $applicationData
        foreach ($argument in @('--batch', '--add-to-archive', $input)) {
            $start.ArgumentList.Add($argument)
        }
        $process = [System.Diagnostics.Process]::Start($start)
        try {
            if (-not $process.WaitForExit(60000)) {
                $process.Kill()
                $process.WaitForExit()
                throw 'Versioned launcher smoke timed out.'
            }
            if ($process.ExitCode -ne 0) {
                throw "Versioned launcher failed ($($process.ExitCode))."
            }
        } finally {
            $process.Dispose()
        }
        if (-not (Test-Path -LiteralPath $output -PathType Leaf) -or
            -not (Test-Path -LiteralPath $history -PathType Leaf) -or
            (Get-Item -LiteralPath $history).Length -le $before -or
            (Test-Path -LiteralPath (Join-Path $Directory 'userdata'))) {
            throw 'Launcher did not preserve external userdata contract.'
        }
        Assert-UserFile
    }
    Invoke-PersistentLauncher -Directory $original -Label 'first'
    [void](Get-VerifiedDeployment -Version $oldVersion)

    [void](Invoke-BundleOperation -Bundle $second -Operation update)
    $updated = Get-VerifiedDeployment -Version $newVersion
    if ($updated -eq $original) { throw 'Update did not activate a separate deployment.' }
    Assert-UserFile
    $checks.update_verified = $true
    Invoke-PersistentLauncher -Directory $updated -Label 'updated'
    [void](Get-VerifiedDeployment -Version $newVersion)

    [System.IO.File]::WriteAllText((Join-Path $updated $markerName), 'damaged', [System.Text.Encoding]::ASCII)
    [void](Invoke-Installer -Arguments @('verify', '--package-id', $id, '--target', $target,
        '--data-root', $data) -ExpectedExit 1)
    $checks.corruption_rejected = $true
    [void](Invoke-BundleOperation -Bundle $second -Operation repair)
    $repaired = Get-VerifiedDeployment -Version $newVersion
    if ($repaired -eq $updated) { throw 'Repair did not activate a new verified deployment.' }
    Assert-UserFile
    $checks.repair_verified = $true
    Invoke-PersistentLauncher -Directory $repaired -Label 'repaired'
    [void](Get-VerifiedDeployment -Version $newVersion)

    [void](Invoke-BundleOperation -Bundle $second -Operation rollback)
    $rolledBack = Get-VerifiedDeployment -Version $oldVersion
    if ($rolledBack -ne $original) { throw 'Rollback did not restore original deployment.' }
    Assert-UserFile
    $checks.rollback_verified = $true
    Invoke-PersistentLauncher -Directory $rolledBack -Label 'rollback'
    [void](Get-VerifiedDeployment -Version $oldVersion)
    $historyPath = Join-Path $applicationData 'history.log'
    $historyHash = (Get-FileHash -LiteralPath $historyPath -Algorithm SHA256).Hash

    [void](Invoke-Installer -Arguments @('uninstall', '--package-id', $id, '--target', $target,
        '--data-root', $data, '--confirm-uninstall', 'YES'))
    if (Test-Path -LiteralPath (Join-Path (Join-Path $target '.turkuaz-installer') $id)) {
        throw 'Managed deployment survived uninstall.'
    }
    [void](Invoke-Installer -Arguments @('verify', '--package-id', $id, '--target', $target,
        '--data-root', $data) -ExpectedExit 1)
    Assert-UserFile
    $checks.uninstall_verified = $true
    $checks.external_userdata_preserved = $true
    if ((Get-FileHash -LiteralPath $historyPath -Algorithm SHA256).Hash -cne $historyHash) {
        throw 'Uninstall modified application history.'
    }
    $checks.persistent_launcher_userdata_verified = $true

    $record = [ordered]@{
        test_only = $true
        signed_lifecycle_verified = $true
        package_id = $id
        fixture_versions = @($oldVersion, $newVersion)
        same_application_binary = $true
        certificate_sha256 = $pin
        trust_store_installed_to_os = $false
        checks = $checks
    }
} finally {
    if ($null -ne $cert) { $cert.Dispose() }
    if ($null -ne $rsa) { $rsa.Dispose() }
    Remove-Item -LiteralPath $work -Recurse -Force
}
# All native exits (including expected denial) were checked individually.
# Publish evidence only after cleanup, then return an explicit process result.
$record | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $evidence -Encoding utf8
Write-Host 'SIGNED_TEST_LIFECYCLE_INSTALL_UPDATE_REPAIR_ROLLBACK_UNINSTALL_PASS'
exit 0
