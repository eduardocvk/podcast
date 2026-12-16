param(
    [Parameter(Mandatory)] [string] $Platform,
    [Parameter(Mandatory)] [string] $BuildTools,
    [Parameter(Mandatory)] [string] $SigningKey,
    [Parameter(Mandatory)] [string] $Output,
    [string] $SigningAlias = 'androiddebugkey'
)

$ErrorActionPreference = 'Stop'
if (!$env:PODCAST_SIGNING_PASSWORD) { throw 'Set PODCAST_SIGNING_PASSWORD for the signing key.' }

function Run-Tool($Executable, $Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Executable failed with exit code $LASTEXITCODE" }
}

$androidJar = Join-Path $Platform 'android.jar'
$assets = Join-Path $PSScriptRoot '../docs'
$source = Join-Path $PSScriptRoot 'src/main'
$temp = New-Item -ItemType Directory -Force -Path (Join-Path $PSScriptRoot 'build')
$classes = New-Item -ItemType Directory -Force -Path (Join-Path $temp.FullName 'classes')
$dex = New-Item -ItemType Directory -Force -Path (Join-Path $temp.FullName 'dex')
$generated = New-Item -ItemType Directory -Force -Path (Join-Path $temp.FullName 'generated')
$archive = Join-Path $temp.FullName 'resources.zip'
$unsigned = Join-Path $temp.FullName 'unsigned.apk'
$aligned = Join-Path $temp.FullName 'aligned.apk'

Run-Tool (Join-Path $BuildTools 'aapt2.exe') @('compile', '--dir', (Join-Path $source 'res'), '-o', $archive)
# aapt2 alone does not expand Gradle manifest placeholders.
$manifest = Join-Path $temp.FullName 'AndroidManifest.xml'
$template = [IO.File]::ReadAllText((Join-Path $source 'AndroidManifest.xml'))
[IO.File]::WriteAllText($manifest, $template.Replace('${applicationId}', 'com.eduardocvk.podcast'))
Run-Tool (Join-Path $BuildTools 'aapt2.exe') @('link', '-I', $androidJar, '--manifest', $manifest, '--java', $generated.FullName, '-A', $assets, '-o', $unsigned, $archive)
$sources = @((Get-ChildItem -LiteralPath (Join-Path $source 'java') -Recurse -Filter '*.java').FullName) + @((Get-ChildItem -LiteralPath $generated.FullName -Recurse -Filter '*.java').FullName)
Run-Tool 'javac' (@('--release', '8', '-classpath', $androidJar, '-d', $classes.FullName) + $sources)
$classFiles = (Get-ChildItem -LiteralPath $classes.FullName -Recurse -Filter '*.class').FullName
Run-Tool 'java' (@('-cp', (Join-Path $BuildTools 'lib/d8.jar'), 'com.android.tools.r8.D8', '--lib', $androidJar, '--min-api', '26', '--output', $dex.FullName) + $classFiles)

$apk = [System.IO.Compression.ZipFile]::Open($unsigned, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk, (Join-Path $dex.FullName 'classes.dex'), 'classes.dex') | Out-Null
} finally { $apk.Dispose() }
Run-Tool (Join-Path $BuildTools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)
$signer = Join-Path $BuildTools 'lib/apksigner.jar'
Run-Tool 'java' @('-jar', $signer, 'sign', '--ks', $SigningKey, '--ks-key-alias', $SigningAlias, '--ks-pass', 'env:PODCAST_SIGNING_PASSWORD', '--v4-signing-enabled', 'false', '--out', $Output, $aligned)
Run-Tool 'java' @('-jar', $signer, 'verify', '--verbose', $Output)

