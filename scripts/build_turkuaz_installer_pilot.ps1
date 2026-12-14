# Dosya Yolu: REPO_ROOT/scripts/build_turkuaz_installer_pilot.ps1
# Amac: Self-contained UniZip app-image'i sabit TurkuazInstaller Community surumuyle pilot Setup EXE'ye paketlemek
# Modul - PowerShell Tool
# Version: 0.1.10
# Aciklama: Imzasiz pilot, occupied target reddi, payload ve kullanici dosyasi koruma kaniti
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
if (-not (Test-Path -LiteralPath (Join-Path $payloadRoot 'runtime\bin\server\jvm.dll') -PathType Leaf)) {
    throw 'Bundled Windows JVM is missing.'
}
$runtimeRelease = Join-Path $payloadRoot 'runtime\release'
if (-not (Test-Path -LiteralPath $runtimeRelease -PathType Leaf)) {
    throw 'Bundled Java runtime release metadata is missing.'
}
$bundledJava = @(Get-Content -LiteralPath $runtimeRelease | Where-Object { $_ -match '^JAVA_VERSION=' })
if ($bundledJava.Count -ne 1 -or $bundledJava[0] -notmatch '^JAVA_VERSION="21(?:[.+"-]|$)') {
    throw 'Bundled runtime must be Java 21.'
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

    # Use the installed native launcher, not a development JVM or a mock.
    # The working directory is outside the managed install tree.
    $launcherWork = Join-Path $workRoot 'launcher-smoke'
    [void][System.IO.Directory]::CreateDirectory($launcherWork)
    $sourceFile = Join-Path $launcherWork 'smoke.txt'
    $expectedZip = Join-Path $launcherWork 'smoke.zip'
    [System.IO.File]::WriteAllText($sourceFile, 'UniZip installed launcher smoke', [System.Text.Encoding]::ASCII)
    function Invoke-InstalledBatch {
        param([string]$Verb, [string]$InputPath, [int]$ExpectedExit = 0)
        $process = Start-Process -FilePath $installedEntryPoint `
            -WorkingDirectory $launcherWork `
            -ArgumentList @('--batch', $Verb, ('"' + $InputPath + '"')) `
            -WindowStyle Hidden -PassThru
        try {
            if (-not $process.WaitForExit(60000)) {
                $process.Kill()
                $process.WaitForExit()
                throw "Installed launcher timed out: $Verb"
            }
            if ($process.ExitCode -ne $ExpectedExit) {
                throw "Installed launcher exit mismatch: $Verb expected=$ExpectedExit actual=$($process.ExitCode)"
            }
        } finally {
            $process.Dispose()
        }
    }
    Invoke-InstalledBatch -Verb '--add-to-archive' -InputPath $sourceFile
    if (-not (Test-Path -LiteralPath $expectedZip -PathType Leaf)) {
        throw 'Installed launcher did not create the smoke ZIP.'
    }
    $firstZipHash = (Get-FileHash -LiteralPath $expectedZip -Algorithm SHA256).Hash
    Invoke-InstalledBatch -Verb '--add-to-archive' -InputPath $sourceFile
    $secondZip = Join-Path $launcherWork 'smoke (2).zip'
    if (-not (Test-Path -LiteralPath $secondZip -PathType Leaf) -or
            (Get-FileHash -LiteralPath $expectedZip -Algorithm SHA256).Hash -cne $firstZipHash) {
        throw 'Installed launcher archive collision did not preserve first archive.'
    }
    Invoke-InstalledBatch -Verb '--test' -InputPath $expectedZip
    Invoke-InstalledBatch -Verb '--extract-to-folder' -InputPath $expectedZip
    $extractedFile = Join-Path $launcherWork 'smoke\smoke.txt'
    if (-not (Test-Path -LiteralPath $extractedFile -PathType Leaf)) {
        throw 'Installed launcher did not extract the smoke file.'
    }
    if ((Get-FileHash -LiteralPath $sourceFile -Algorithm SHA256).Hash -cne
            (Get-FileHash -LiteralPath $extractedFile -Algorithm SHA256).Hash) {
        throw 'Installed launcher ZIP roundtrip hash mismatch.'
    }
    Invoke-InstalledBatch -Verb '--hash-sha256' -InputPath $expectedZip
    $sidecar = "$expectedZip.sha256"
    if (-not (Test-Path -LiteralPath $sidecar -PathType Leaf)) {
        throw 'Installed launcher did not create the SHA-256 sidecar.'
    }
    Invoke-InstalledBatch -Verb '--verify-checksum' -InputPath $sidecar
    [System.IO.File]::WriteAllText($sidecar, (('0' * 64) + '  smoke.zip' + "`n"),
        [System.Text.Encoding]::ASCII)
    Invoke-InstalledBatch -Verb '--verify-checksum' -InputPath $sidecar -ExpectedExit 2
    Write-Host 'INSTALLED_UNIZIP_BATCH_ROUNDTRIP_AND_CHECKSUM_PASS'

    # Synthetic user files are deliberately not part of the managed payload.
    # Never use real account credentials, license tokens or user documents.
    $userFixtures = [ordered]@{
        'userdata\settings.yml' = "pilot: true`n"
        'userdata\license.yml' = "edition: community`n"
        'userdata\updates\personal-note.txt' = 'unmanaged update directory fixture'
        'personal.txt' = 'unmanaged root file fixture'
    }
    $preservationInventory = @(
        foreach ($relative in $userFixtures.Keys) {
            $fixturePath = Join-Path $smokeTarget $relative
            if (Test-Path -LiteralPath $fixturePath) {
                throw "User preservation fixture would overwrite an existing file: $relative"
            }
            [void][System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($fixturePath))
            [System.IO.File]::WriteAllText($fixturePath, $userFixtures[$relative],
                [System.Text.Encoding]::UTF8)
            [pscustomobject][ordered]@{
                path = $relative
                bytes = (Get-Item -LiteralPath $fixturePath).Length
                sha256 = (Get-FileHash -LiteralPath $fixturePath -Algorithm SHA256).Hash.ToLowerInvariant()
            }
        }
    )
    # The pinned unsigned CLI deliberately accepts only a new target.
    # Reinstall/repair must not silently become an untrusted replacement.
    function Assert-OccupiedTargetRefused {
        param([Parameter(Mandatory = $true)][string]$Target)
        $before = @(Get-PayloadInventory -Root $Target)
        $beforeDirectories = @(Get-ChildItem -LiteralPath $Target -Directory -Recurse -Force |
            ForEach-Object { [System.IO.Path]::GetRelativePath($Target, $_.FullName) } |
            Sort-Object)
        $process = Start-Process -FilePath $setupPath `
            -ArgumentList @('install-local-self', '--target', ('"' + $Target + '"')) `
            -WindowStyle Hidden -PassThru
        try {
            if (-not $process.WaitForExit(60000)) {
                $process.Kill()
                $process.WaitForExit()
                throw 'Occupied-target refusal timed out.'
            }
            if ($process.ExitCode -ne 1) {
                throw "Occupied target must be refused with exit 1; got $($process.ExitCode)"
            }
        } finally {
            $process.Dispose()
        }
        $after = @(Get-PayloadInventory -Root $Target)
        $afterDirectories = @(Get-ChildItem -LiteralPath $Target -Directory -Recurse -Force |
            ForEach-Object { [System.IO.Path]::GetRelativePath($Target, $_.FullName) } |
            Sort-Object)
        if ((ConvertTo-Json -InputObject $before -Depth 4 -Compress) -cne
                (ConvertTo-Json -InputObject $after -Depth 4 -Compress) -or
            (ConvertTo-Json -InputObject $beforeDirectories -Compress) -cne
                (ConvertTo-Json -InputObject $afterDirectories -Compress)) {
            throw 'Refused install changed the existing target tree.'
        }
        return $before.Count
    }

    $foreignTarget = Join-Path $workRoot 'foreign folder'
    [void][System.IO.Directory]::CreateDirectory($foreignTarget)
    [System.IO.File]::WriteAllText((Join-Path $foreignTarget 'keep.txt'),
        'foreign file must not be overwritten', [System.Text.Encoding]::ASCII)
    $foreignPreservedCount = Assert-OccupiedTargetRefused -Target $foreignTarget
    if ($foreignPreservedCount -ne 1) { throw 'Unexpected foreign fixture inventory.' }
    $installedPreservedCount = Assert-OccupiedTargetRefused -Target $smokeTarget
    if ($installedPreservedCount -lt ($payloadInventory.Count + $preservationInventory.Count)) {
        throw 'Existing install inventory is incomplete.'
    }
    Write-Host "OCCUPIED_TARGETS_REFUSED_UNCHANGED: foreign=$foreignPreservedCount installed=$installedPreservedCount"

    Assert-OrdinaryTree -Path $smokeTarget
    Invoke-Checked -Description 'UniZip pilot uninstall smoke' -Action {
        & $cli uninstall-local --package-id $packageId --target $smokeTarget --confirm-uninstall YES
    }
    foreach ($file in $payloadInventory) {
        if (Test-Path -LiteralPath (Join-Path $smokeTarget $file.path)) {
            throw "Pilot uninstall left a managed payload file behind: $($file.path)"
        }
    }
    Write-Host "All $($payloadInventory.Count) managed payload files removed."
    Assert-OrdinaryTree -Path $smokeTarget
    foreach ($fixture in $preservationInventory) {
        $remaining = Join-Path $smokeTarget $fixture.path
        if (-not (Test-Path -LiteralPath $remaining -PathType Leaf)) {
            throw "Uninstall removed an unmanaged user file: $($fixture.path)"
        }
        if ((Get-Item -LiteralPath $remaining).Length -ne $fixture.bytes -or
                (Get-FileHash -LiteralPath $remaining -Algorithm SHA256).Hash.ToLowerInvariant() -cne $fixture.sha256) {
            throw "Uninstall modified an unmanaged user file: $($fixture.path)"
        }
    }
    Write-Host "UNMANAGED_USER_FILES_PRESERVED: $($preservationInventory.Count)"

    # Signed lifecycle uses a separate test package ID, isolated target/state,
    # and ephemeral in-memory CMS signing key. No test bundle is published.
    & pwsh -NoLogo -NoProfile -NonInteractive -File (Join-Path $PSScriptRoot 'test_turkuaz_signed_lifecycle.ps1') `
        -InstallerCli $cli -PayloadDirectory $payloadRoot `
        -WorkDirectory (Join-Path $workRoot 'signed-lifecycle') `
        -EvidencePath (Join-Path $stage 'UniZip-SignedLifecycle-TEST.json')
    if ($LASTEXITCODE -ne 0) {
        throw "Signed lifecycle process failed (exit $LASTEXITCODE)."
    }
    $signedEvidence = Get-Content -LiteralPath (Join-Path $stage 'UniZip-SignedLifecycle-TEST.json') -Raw | ConvertFrom-Json
    if (-not $signedEvidence.signed_lifecycle_verified) { throw 'Signed lifecycle evidence missing.' }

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
        java_build_runtime = $javaVersion
        bundled_java_release = $bundledJava[0]
        installed_launcher_smoke = $true
        archive_collision_verified = $true
        invalid_checksum_rejected = $true
        unmanaged_user_files_preserved = $true
        unmanaged_user_file_count = $preservationInventory.Count
        unsigned_occupied_target_refused = $true
        occupied_target_cases = 2
        occupied_foreign_file_count = $foreignPreservedCount
        occupied_installed_file_count = $installedPreservedCount
        signed_update_repair_verified = $signedEvidence.signed_lifecycle_verified
        signed_lifecycle_test_only = $true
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
    ConvertTo-Json -InputObject $preservationInventory -Depth 4 | Set-Content `
        -LiteralPath (Join-Path $stage 'UniZip-UserPreservation-SHA256.json') `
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
}
finally {
    if (Test-Path -LiteralPath $workRoot) {
        Remove-Item -LiteralPath $workRoot -Recurse -Force
    }
}
# Successful packaging and cleanup must not inherit a previous native denial.
Write-Host "UniZip TurkuazInstaller pilot verified: $outputRoot"
exit 0
