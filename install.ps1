# Installs prettTV and its included RBTV+ companion. Keeps existing RBTV installations.
[CmdletBinding()]
param(
    [switch]$NoBuild,
    [switch]$LauncherOnly,
    [string]$Tv = $env:TV,
    [string]$Adb = 'adb',
    [int]$AdbPort = 5037,
    [string]$CompanionApk = $env:RBTV_APK
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
function Invoke-Adb([string[]]$Arguments) {
    $output = & $Adb -P $AdbPort -s $Tv @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw "ADB failed: $($output -join [Environment]::NewLine)" }
    $text = $output -join [Environment]::NewLine
    if ($text -match '(?im)^[ \t]*(?:adb:[ \t]*)?(?:error\b|failure\b|failed\b|permission denial\b|security exception\b|exception\b|[\w.]+Exception:)') {
        throw "Android rejected the command: $text"
    }
    return $text
}
function Get-PrettTvBundle {
    $entries = Get-ChildItem -LiteralPath $PSScriptRoot -Force
    $manifests = @($entries | Where-Object { $_.Name -eq 'update-manifest.json' })
    $launchers = @($entries | Where-Object { $_.Name -like 'prettTV-*.apk' })
    if ($manifests.Count -eq 0 -and $launchers.Count -eq 0) { return }

    # A partial or ambiguous release must never fall back to a local build.
    if ($manifests.Count -ne 1 -or $launchers.Count -ne 1 -or $manifests[0].Name -cne 'update-manifest.json') {
        throw 'A release needs update-manifest.json and exactly one prettTV launcher APK. Extract it into an empty directory.'
    }
    foreach ($file in @($manifests[0], $launchers[0])) {
        if ($file -isnot [IO.FileInfo] -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -or $file.Length -le 0) {
            throw 'The release manifest and launcher APK must be nonempty regular files, not links.'
        }
    }
    if ($manifests[0].Length -gt 32768) { throw 'Release manifest is too large.' }
    $json = Get-Content -LiteralPath $manifests[0].FullName -Raw -Encoding UTF8
    # Schema 1 has only plain ASCII strings and integers. Each colon introduces
    # one value. Count before conversion because ConvertFrom-Json collapses duplicate keys.
    $fields = 'schemaVersion','packageName','versionCode','versionName','apkAsset','apkSha256','signingCertificateSha256'
    if ($json -cnotmatch '\A\s*\{[A-Za-z0-9.:,\s"-]*[0-9"]\s*\}\s*\z' -or [regex]::Matches($json, ':').Count -ne $fields.Count) {
        throw 'Invalid release manifest. Expected one flat object without duplicate keys.'
    }
    $manifest = ConvertFrom-Json -InputObject $json
    if (Compare-Object -CaseSensitive -ReferenceObject $fields -DifferenceObject @($manifest.PSObject.Properties.Name)) {
        throw 'Invalid release manifest field names.'
    }
    $component = '(?:0|[1-9][0-9]*)'
    if (($manifest.schemaVersion -isnot [int] -and $manifest.schemaVersion -isnot [long]) -or $manifest.schemaVersion -ne 1 -or
        $manifest.packageName -isnot [string] -or $manifest.packageName -cne 'dev.zane.pretttv' -or
        ($manifest.versionCode -isnot [int] -and $manifest.versionCode -isnot [long]) -or $manifest.versionCode -le 0 -or
        $manifest.versionName -isnot [string] -or $manifest.versionName -notmatch "\A$component\.$component\.$component\z") {
        throw 'Invalid release schema, package or version.'
    }
    $expectedName = "prettTV-$($manifest.versionName).apk"
    if ($manifest.apkAsset -isnot [string] -or $manifest.apkAsset -cne $expectedName -or $launchers[0].Name -cne $expectedName) {
        throw 'The launcher APK filename must match the release manifest and version.'
    }
    # This pins the declared signer. The release pipeline independently verifies APK signatures.
    $signer = '46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded'
    if ($manifest.signingCertificateSha256 -isnot [string] -or $manifest.signingCertificateSha256 -ne $signer) {
        throw 'Unexpected signing certificate in release manifest.'
    }
    if ($manifest.apkSha256 -isnot [string] -or $manifest.apkSha256 -notmatch '\A[0-9a-fA-F]{64}\z' -or
        (Get-FileHash -LiteralPath $launchers[0].FullName -Algorithm SHA256).Hash -ne $manifest.apkSha256) {
        throw 'prettTV checksum mismatch. No APK was installed.'
    }
    return $manifest
}
function Assert-PrettTvInstalled($Bundle) {
    $dump = Invoke-Adb -Arguments @('shell','dumpsys','package','dev.zane.pretttv')
    $packages = @($dump -csplit '(?m)^[ \t]*Package \[' | Where-Object { $_ -cmatch '\Adev\.zane\.pretttv\](?=[\s:]|\z)' })
    if ($packages.Count -ne 1 -or $packages[0] -cnotmatch '(?m)^[ \t]*versionCode=([1-9][0-9]*)(?=\s|\z)') {
        throw 'Android did not confirm the installed prettTV package and version code.'
    }
    $code = $Matches[1]
    if ($packages[0] -cnotmatch '(?m)^[ \t]*versionName=(\S+)[ \t]*\r?$') {
        throw 'Android did not confirm the installed prettTV version name.'
    }
    $name = $Matches[1]
    if ($Bundle -and ($code -cne [string]$Bundle.versionCode -or $name -cne $Bundle.versionName)) {
        throw "Android reports prettTV $name ($code), which does not match the release manifest."
    }
}
$bundle = Get-PrettTvBundle
if (-not $Tv) {
    $devices = @(& $Adb -P $AdbPort devices | Select-String '^([^\s]+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value })
    if ($devices.Count -ne 1) { throw 'Use -Tv with one serial from adb devices.' }
    $Tv = $devices[0]
}
if ((Invoke-Adb -Arguments @('shell','pm','list','features')) -cnotmatch '(?m)^feature:android\.software\.leanback\r?$') { throw 'The selected device is not Android TV.' }
if ($bundle) {
    $apk = Join-Path $PSScriptRoot $bundle.apkAsset
} else {
    $apk = Join-Path $PSScriptRoot 'launcher/app/build/outputs/apk/release/app-release.apk'
    if (-not $NoBuild) {
        & ./launcher/gradlew.bat -p launcher :app:assembleRelease
        if ($LASTEXITCODE -ne 0) { throw 'Build failed. JDK 17 and Android SDK 34 are required.' }
    }
}
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "Launcher APK missing: $apk" }
$rbtv = $null
if (-not $LauncherOnly) {
    if ((Invoke-Adb -Arguments @('shell','pm','list','packages','com.rblive.app')) -cmatch '(?m)^package:com\.rblive\.app\r?$') {
        Write-Output 'RBTV+ is already installed; keeping its version and data.'
    } else {
        if ($CompanionApk) {
            $rbtv = $CompanionApk
        } else {
            $rbtv = Join-Path $PSScriptRoot 'RBTV-3.0.320.apk'
            if (-not (Test-Path -LiteralPath $rbtv)) {
                $cache = Join-Path $PSScriptRoot 'results/companions'
                New-Item -ItemType Directory -Path $cache -Force | Out-Null
                $rbtv = Join-Path $cache 'RBTV-3.0.320.apk'
                if (-not (Test-Path -LiteralPath $rbtv)) {
                    Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/draco1738/prettTV/releases/download/v0.2.3/RBTV-3.0.320.apk' -OutFile "$rbtv.download" -TimeoutSec 180
                    Move-Item -LiteralPath "$rbtv.download" -Destination $rbtv -Force
                }
            }
        }
        $expected = '5e7f0b4eb571d4c662678cad8cd18254ec8abd55ead230d2f8e7ab684ff8f279'
        if ((Get-FileHash -LiteralPath $rbtv -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) { throw 'RBTV+ checksum mismatch. No APK was installed.' }
    }
}
$output = Invoke-Adb -Arguments @('install','-r',$apk)
if ($output -cnotmatch '(?m)^Success[ \t]*\r?$') { throw "prettTV install failed: $output" }
Assert-PrettTvInstalled $bundle
Write-Output 'prettTV installed.'
if ($rbtv) {
    $output = Invoke-Adb -Arguments @('install','-r',$rbtv)
    if ($output -cnotmatch '(?m)^Success[ \t]*\r?$') { throw "prettTV installed, but RBTV+ installation failed: $output" }
    Write-Output 'Included RBTV+ installed.'
}
$launch = Invoke-Adb -Arguments @('shell','am','start','-W','-n','dev.zane.pretttv/fi.jommi.rivi.MainActivity')
if ([regex]::Matches($launch, '(?m)^[ \t]*Status:').Count -ne 1 -or
    $launch -cnotmatch '(?m)^[ \t]*Status:[ \t]+ok[ \t]*\r?$') {
    throw "prettTV launch was not confirmed: $launch"
}
Write-Output 'Choose prettTV under Settings > Choose default Home app. Existing Home apps and Android special-access permissions are unchanged.'
