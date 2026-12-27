<#
.SYNOPSIS
Builds and signs the Android co-install test APK from the original game package.
.PARAMETER ToolsPath
Directory with apktool.jar, android.jar, webkit.aar, d8.jar and apksig.jar.
.PARAMETER WorkPath
New working directory for the decoded APK and compiled plugin.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$OriginalApk,
    [Parameter(Mandatory)][string]$SigningFile,
    [Parameter(Mandatory)][string]$ToolsPath,
    [Parameter(Mandatory)][string]$WorkPath,
    [string]$OutputPath = (Join-Path $PSScriptRoot '../fkg-android'),
    [string]$SigningAlias = 'signing-key',
    [string]$OutputApkName = '花騎士A-1.9.29-test.apk',
    [string]$PrebuiltLocales = ''
)

$ErrorActionPreference = 'Stop'

function Invoke-Checked {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed with exit code $LASTEXITCODE" }
}

if (-not $env:FKG_SIGNING_PASSWORD) { throw 'Set FKG_SIGNING_PASSWORD before building' }
if (Test-Path -LiteralPath $WorkPath) { throw 'Choose a new WorkPath for a fresh APK decode' }
$original = (Resolve-Path -LiteralPath $OriginalApk).Path
$signing = (Resolve-Path -LiteralPath $SigningFile).Path
$tools = (Resolve-Path -LiteralPath $ToolsPath).Path
$work = (New-Item -ItemType Directory -Path $WorkPath).FullName
$output = (New-Item -ItemType Directory -Path $OutputPath -Force).FullName

$apktool = Join-Path $tools 'apktool.jar'
$android = Join-Path $tools 'android.jar'
$d8 = Join-Path $tools 'd8.jar'
$apksig = Join-Path $tools 'apksig.jar'
$framework = Join-Path $work 'framework'
$decoded = Join-Path $work 'decoded'
$rebuilt = Join-Path $work 'rebuilt.apk'
$bundle = Join-Path $output 'Documents-locales.zip'
$unsigned = Join-Path $work 'unsigned.apk'
$signed = Join-Path $work 'signed.apk'

$previousTemp = $env:TEMP
try {
    $env:TEMP = $tools
    Invoke-Checked java @('-jar', $apktool, 'd', '-p', $framework, '-o', $decoded, $original)
    $prepareArgs = @((Join-Path $PSScriptRoot 'prepare.py'), $decoded, $bundle)
    if ($PrebuiltLocales) {
        $prepareArgs += @('--prebuilt-locales', (Resolve-Path -LiteralPath $PrebuiltLocales).Path)
    }
    Invoke-Checked python $prepareArgs
    Invoke-Checked java @('-jar', $apktool, 'b', '-p', $framework, '-o', $rebuilt, $decoded)
} finally {
    $env:TEMP = $previousTemp
}

$webkitPath = Join-Path $work 'webkit'
Invoke-Checked python @('-m', 'zipfile', '-e', (Join-Path $tools 'webkit.aar'), $webkitPath)
$webkit = Join-Path $webkitPath 'classes.jar'
$classes = (New-Item -ItemType Directory -Path (Join-Path $work 'classes')).FullName
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' | ForEach-Object FullName)
Invoke-Checked javac (@('--release', '8', '-encoding', 'UTF-8', '-cp', "$android;$webkit", '-d', $classes) + $sources)
$jar = Join-Path $work 'plugin.jar'
Invoke-Checked jar @('cf', $jar, '-C', $classes, '.')
Invoke-Checked java @('-cp', $d8, 'com.android.tools.r8.D8', '--min-api', '24',
    '--lib', $android, '--output', $work, $jar, $webkit)

Invoke-Checked python @((Join-Path $PSScriptRoot 'package-apk.py'), $rebuilt, (Join-Path $work 'classes.dex'), $unsigned)
Invoke-Checked java @('-cp', $apksig, (Join-Path $PSScriptRoot 'SignApk.java'), $signing, $SigningAlias, $unsigned, $signed)
Copy-Item -LiteralPath $signed -Destination (Join-Path $output $OutputApkName)
