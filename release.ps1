param([string]$Gradle = "$PSScriptRoot/gradlew.bat")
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

& $Gradle -p $PSScriptRoot :app:assembleRelease --console=plain
if ($LASTEXITCODE) { throw 'Gradle release build failed' }
$out = "$PSScriptRoot/app/build/outputs/apk/release"
$metadata = Get-Content "$out/output-metadata.json" -Raw | ConvertFrom-Json
$item = $metadata.elements[0]
if ($metadata.applicationId -ne 'com.cbdesigns.homecloud' -or
    $item.versionCode -ne [int]$version.versionCode -or $item.versionName -ne $version.versionName) {
    throw 'Unexpected app ID or version'
}
$apk = "$out/HomeCloud-Android-$($item.versionName).apk"
$secure = Get-Content "$dir/password.dpapi" | ConvertTo-SecureString
try {
    $env:HC_RELEASE_PASSWORD = [Net.NetworkCredential]::new('', $secure).Password
    java -jar $signer sign --ks $key --ks-key-alias HomeCloud --ks-pass env:HC_RELEASE_PASSWORD --key-pass env:HC_RELEASE_PASSWORD --out "$apk.tmp" "$out/$($item.outputFile)"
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
Write-Output "Verified release $apk (build $($item.versionCode))"
