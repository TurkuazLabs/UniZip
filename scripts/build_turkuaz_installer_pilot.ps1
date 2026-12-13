# Dosya Yolu: REPO_ROOT/scripts/build_turkuaz_installer_pilot.ps1
# Amac: Self-contained UniZip app-image'i sabit TurkuazInstaller Community surumuyle pilot Setup EXE'ye paketlemek
# Modul - PowerShell Tool
# Version: 0.1.5
# Aciklama: Imzasiz pilot, tum payload SHA-256 ve yonetilen dosya kaldirma kaniti
# Bagimli Oldugu Katman: Tool | Config

[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$InstallerCheckout,

    [Parameter(Mandatory = $true)]
    [string]$PayloadDirectory,

    [Parameter(Mandatory = $true)]
    [string]$OutputDirectory
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$installerRevision = '987603a6784d16e5b2f7d1b64b248c03582d199c'
$installerVersion = '0.2.23'
$applicationVersion = '0.3.1'
$packageId = 'unizip'
$entryPoint = 'UniZip.exe'

function Invoke-Checked {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Description,

        [Parameter(Mandatory = $true)]
        [scriptblock]$Action
    )

    & $Action
    if ($LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $LASTEXITCODE."
    }
}

function Assert-OrdinaryTree {
    param([Parameter(Mandatory = $true)][string]$Path)

    $rootItem = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
    if (($rootItem.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw "Reparse point refused: $Path"
    }

    foreach ($item in Get-ChildItem -LiteralPath $Path -Recurse -Force) {
        if (($item.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
            throw "Reparse point refused: $($item.FullName)"
        }
    }
}

function Get-PayloadInventory {
    param([Parameter(Mandatory = $true)][string]$Root)

    Assert-OrdinaryTree -Path $Root
    $files = @(Get-ChildItem -LiteralPath $Root -File -Recurse -Force | Sort-Object FullName)
    if ($files.Count -eq 0) {
        throw 'Payload inventory is empty.'
    }
    foreach ($file in $files) {
        $relative = [System.IO.Path]::GetRelativePath($Root, $file.FullName)
        [pscustomobject][ordered]@{
            path = $relative
            bytes = $file.Length
            sha256 = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        }
    }
}

$repoRoot = (Resolve-Path -LiteralPath (Split-Path -Parent $PSScriptRoot)).Path
$installerRoot = (Resolve-Path -LiteralPath $InstallerCheckout).Path
$payloadRoot = (Resolve-Path -LiteralPath $PayloadDirectory).Path
$outputRoot = [System.IO.Path]::GetFullPath($OutputDirectory)
$resolvedApplicationVersion = (Get-Content -LiteralPath (Join-Path $repoRoot 'version.txt') -Raw).Trim()

if ($resolvedApplicationVersion -ne $applicationVersion) {
    throw "UniZip version must be $applicationVersion for this pilot; found $resolvedApplicationVersion."
}
if (Test-Path -LiteralPath $outputRoot) {
    throw "Output directory already exists; refusing to overwrite: $outputRoot"
}
Assert-OrdinaryTree -Path $payloadRoot
$payloadEntryPoint = Join-Path $payloadRoot $entryPoint
if (-not (Test-Path -LiteralPath $payloadEntryPoint -PathType Leaf)) {
    throw "UniZip payload entry point is missing: $payloadEntryPoint"
}

$sourceRevision = (& git -C $repoRoot rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $sourceRevision -notmatch '^[0-9a-f]{40}$') {
    throw 'UniZip source revision could not be verified.'
}
$rustVersion = (& rustc --version).Trim()
if ($LASTEXITCODE -ne 0) { throw 'Rust compiler version unavailable.' }
$javaVersion = (& java --version | Select-Object -First 1).Trim()
if ($LASTEXITCODE -ne 0) { throw 'Java runtime version unavailable.' }
$payloadInventory = @(Get-PayloadInventory -Root $payloadRoot)
$runtimeEntry = Join-Path $payloadRoot 'runtime\bin\java.exe'
if (-not (Test-Path -LiteralPath $runtimeEntry -PathType Leaf)) {
    if (-not (Test-Path -LiteralPath (Join-Path $payloadRoot 'runtime\bin\server\jvm.dll') -PathType Leaf)) {
        throw 'Bundled Windows JVM is missing.'
    }
}

$actualRevision = (& git -C $installerRoot rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $actualRevision -ne $installerRevision) {
    throw "TurkuazInstaller checkout is not the reviewed pilot revision $installerRevision."
}

$installerManifest = Join-Path $installerRoot 'rust\Cargo.toml'
if (-not (Test-Path -LiteralPath $installerManifest -PathType Leaf)) {
    throw 'TurkuazInstaller Rust workspace manifest is missing.'
}

$workRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("unizip-turkuaz-pilot-" + [guid]::NewGuid().ToString('N'))
$cargoTarget = Join-Path $workRoot 'cargo-target'
$stage = Join-Path $workRoot 'stage'
$smokeTarget = Join-Path $workRoot 'installed'
[void][System.IO.Directory]::CreateDirectory($stage)

try {
    Invoke-Checked -Description 'TurkuazInstaller CLI build' -Action {
        cargo build --locked --manifest-path $installerManifest `
            -p turkuaz-installer-cli --release --bin turkuaz-installer `
            --target-dir $cargoTarget
    }
    $builtInstaller = Join-Path $cargoTarget 'release\turkuaz-installer.exe'
    $cli = Join-Path $workRoot 'turkuaz-installer-cli.exe'
    Copy-Item -LiteralPath $builtInstaller -Destination $cli
    $reportedVersion = (& $cli --version).Trim()
    if ($LASTEXITCODE -ne 0 -or $reportedVersion -ne "Turkuaz Installer v$installerVersion") {
        throw "Unexpected TurkuazInstaller version: $reportedVersion"
    }

    Invoke-Checked -Description 'TurkuazInstaller Studio stub build' -Action {
        cargo build --locked --manifest-path $installerManifest `
            -p turkuaz-installer-cli --release --bin turkuaz-installer `
            --features setup-authoring-gui --target-dir $cargoTarget
    }
    $studioStub = Join-Path $workRoot 'turkuaz-setup-studio-stub.exe'
    Copy-Item -LiteralPath $builtInstaller -Destination $studioStub

    $packageName = "UniZip-v$applicationVersion.tzpkg"
    $setupName = "UniZip-TurkuazSetup-v$applicationVersion-PILOT.exe"
    $packagePath = Join-Path $stage $packageName
    $setupPath = Join-Path $stage $setupName

    Invoke-Checked -Description 'UniZip package build' -Action {
        & $cli build-package --package-id $packageId --version $applicationVersion `
            --source $payloadRoot --output $packagePath --executable $entryPoint
    }
    Invoke-Checked -Description 'UniZip native setup build' -Action {
        & $cli build-native-setup --stub $studioStub --package $packagePath --output $setupPath
    }

    $installProcess = Start-Process -FilePath $setupPath `
        -ArgumentList @('install-local-self', '--target', ('"' + $smokeTarget + '"')) `
        -WindowStyle Hidden -Wait -PassThru
    if ($installProcess.ExitCode -ne 0) {
        throw "UniZip pilot install smoke failed with exit code $($installProcess.ExitCode)."
    }
    $installedEntryPoint = Join-Path $smokeTarget $entryPoint
    if (-not (Test-Path -LiteralPath $installedEntryPoint -PathType Leaf)) {
        throw 'Pilot setup did not install the UniZip executable.'
    }
    Assert-OrdinaryTree -Path $smokeTarget
    foreach ($file in $payloadInventory) {
        $installedPath = Join-Path $smokeTarget $file.path
        if (-not (Test-Path -LiteralPath $installedPath -PathType Leaf)) {
            throw "Installed payload file is missing: $($file.path)"
        }
        $installedFile = Get-Item -LiteralPath $installedPath
        $installedHash = (Get-FileHash -LiteralPath $installedPath -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($installedFile.Length -ne $file.bytes -or $installedHash -cne $file.sha256) {
            throw "Installed payload mismatch: $($file.path)"
        }
    }
    Write-Host "All $($payloadInventory.Count) managed payload files verified by SHA-256 and length."
    Invoke-Checked -Description 'UniZip pilot uninstall smoke' -Action {
        & $cli uninstall-local --package-id $packageId --target $smokeTarget --confirm-uninstall YES
    }
    foreach ($file in $payloadInventory) {
        if (Test-Path -LiteralPath (Join-Path $smokeTarget $file.path)) {
            throw "Pilot uninstall left a managed payload file behind: $($file.path)"
        }
    }
    Write-Host "All $($payloadInventory.Count) managed payload files removed."

    $setupHash = (Get-FileHash -LiteralPath $setupPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $packageHash = (Get-FileHash -LiteralPath $packagePath -Algorithm SHA256).Hash.ToLowerInvariant()
    [System.IO.File]::WriteAllText(
        "$setupPath.sha256",
        "$setupHash  $setupName`n",
        [System.Text.Encoding]::ASCII
    )
    [System.IO.File]::WriteAllText(
        "$packagePath.sha256",
        "$packageHash  $packageName`n",
        [System.Text.Encoding]::ASCII
    )

    $metadata = [ordered]@{
        product = 'UniZip'
        application_version = $applicationVersion
        source_revision = $sourceRevision
        ci_run_id = $env:GITHUB_RUN_ID
        ci_run_attempt = $env:GITHUB_RUN_ATTEMPT
        architecture = 'windows-x64'
        channel = 'unsigned-pilot'
        rust_compiler = $rustVersion
        java_runtime = $javaVersion
        package_id = $packageId
        installer_version = $installerVersion
        installer_revision = $installerRevision
        java_runtime_bundled = $true
        setup_file = $setupName
        setup_sha256 = $setupHash
        setup_bytes = (Get-Item -LiteralPath $setupPath).Length
        package_file = $packageName
        package_sha256 = $packageHash
        package_bytes = (Get-Item -LiteralPath $packagePath).Length
        payload_file_count = $payloadInventory.Count
        payload_sha256_verified = $true
        managed_payload_removed = $true
        install_uninstall_smoke = $true
        code_signed = $false
        production_release = $false
    }
    ConvertTo-Json -InputObject $payloadInventory -Depth 4 | Set-Content `
        -LiteralPath (Join-Path $stage 'UniZip-Payload-SHA256.json') `
        -Encoding utf8
    $metadata | ConvertTo-Json | Set-Content `
        -LiteralPath (Join-Path $stage 'UniZip-TurkuazSetup-PILOT.json') `
        -Encoding utf8
    @'
UniZip TurkuazInstaller Community pilot artifact
NOT A PRODUCTION RELEASE.
The setup is unsigned and intended only for controlled Windows pilot testing.
The existing UniZip portable release path remains authoritative.
'@ | Set-Content -LiteralPath (Join-Path $stage 'PILOT-NOTICE.txt') -Encoding utf8

    [void][System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($outputRoot))
    Move-Item -LiteralPath $stage -Destination $outputRoot
    Write-Host "UniZip TurkuazInstaller pilot verified: $outputRoot"
}
finally {
    if (Test-Path -LiteralPath $workRoot) {
        Remove-Item -LiteralPath $workRoot -Recurse -Force
    }
}
