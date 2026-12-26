param(
    [string]$Gradle = "$PSScriptRoot/gradlew.bat",
    [string]$ArtifactZip,
    [string]$ApkSha256
)
$ErrorActionPreference = 'Stop'
$expected = '0a8848552efbd35e5441d8e90140eaca1909472de4b5ac1f735fe824fa816be1'
$dir = Join-Path $env:LOCALAPPDATA 'CBDesignS/HomeCloud-Signing'
$key = Join-Path $dir 'HomeCloud-Android.jks'
$signer = Join-Path $env:ANDROID_HOME 'build-tools/35.0.0/lib/apksigner.jar'
$version = ConvertFrom-StringData (Get-Content "$PSScriptRoot/version.properties" -Raw)
if ($version.versionName -notmatch '^\d+\.\d+\.\d+$' -or [int]$version.versionCode -lt 2) {
    throw 'Invalid release version'
}
if (!(Test-Path $key) -or !(Test-Path $signer)) { throw 'Missing release key or Android Build Tools' }

$out = "$PSScriptRoot/app/build/outputs/apk/release"
if ($ArtifactZip) {
    if ($ApkSha256 -notmatch '^[a-fA-F0-9]{64}$') { throw 'Supply the APK SHA-256 from the reviewed Actions run summary' }
    $out = "$PSScriptRoot/build/signed"
    New-Item -ItemType Directory -Force -Path $out | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $ArtifactZip).Path)
    try {
        $entry = $zip.GetEntry('app-release-unsigned.apk')
        if (!$entry -or $zip.Entries.Count -ne 1 -or $entry.Length -gt 256MB) { throw 'Unexpected artifact contents' }
        $inputApk = "$out/$ApkSha256.apk"
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $inputApk, $true)
    } finally { $zip.Dispose() }
    if ((Get-FileHash -LiteralPath $inputApk).Hash -ne $ApkSha256) { throw 'Downloaded APK checksum mismatch' }
} else {
    & $Gradle -p $PSScriptRoot :app:assembleRelease --console=plain
    if ($LASTEXITCODE) { throw 'Gradle release build failed' }
    $inputApk = "$out/app-release-unsigned.apk"
}
$tools = Join-Path $env:ANDROID_HOME 'build-tools/35.0.0'
$info = & "$tools/aapt2.exe" dump badging $inputApk
$package = "package: name='com.cbdesigns.homecloud' versionCode='$($version.versionCode)' versionName='$($version.versionName)'"
if ($LASTEXITCODE -or !$info[0].StartsWith($package) -or ($info -match '^application-debuggable')) {
    throw 'Expected a non-debug HomeCloud release matching version.properties'
}
& "$tools/zipalign.exe" -c -P 16 4 $inputApk
if ($LASTEXITCODE) { throw 'APK alignment check failed' }
$apk = "$out/HomeCloud-Android-$($version.versionName).apk"
$secure = Get-Content "$dir/password.dpapi" | ConvertTo-SecureString
try {
    $env:HC_RELEASE_PASSWORD = [Net.NetworkCredential]::new('', $secure).Password
    java -jar $signer sign --ks $key --ks-key-alias HomeCloud --ks-pass env:HC_RELEASE_PASSWORD --key-pass env:HC_RELEASE_PASSWORD --out "$apk.tmp" $inputApk
    if ($LASTEXITCODE) { throw 'Signing failed' }
} finally {
    Remove-Item Env:HC_RELEASE_PASSWORD -ErrorAction SilentlyContinue
    $secure.Dispose()
}
$report = java -jar $signer verify --print-certs "$apk.tmp"
if ($LASTEXITCODE -or !($report -contains "Signer #1 certificate SHA-256 digest: $expected")) {
    throw 'Signature invalid or unexpected signing certificate'
}
Move-Item -LiteralPath "$apk.tmp" -Destination $apk -Force
Write-Output "Verified release $apk (build $($version.versionCode))"
