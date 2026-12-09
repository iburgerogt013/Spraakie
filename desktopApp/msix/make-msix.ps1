# Builds an (unsigned) MSIX for the Microsoft Store from the Compose app image.
# The Store signs the package itself; for local testing, sign it with your own certificate.
#
#   ./make-msix.ps1 -AppDir <...\app\Spraakie> -Version 1.1.1 -Arch x64 -Out Spraakie-x64.msix
#
# Identity values come from Partner Center (Product management > Product identity) and can be
# passed in or set as environment variables MSIX_IDENTITY_NAME, MSIX_PUBLISHER, MSIX_PUBLISHER_DISPLAY_NAME.
param(
    [Parameter(Mandatory = $true)] [string] $AppDir,
    [Parameter(Mandatory = $true)] [string] $Version,
    [Parameter(Mandatory = $true)] [ValidateSet("x64", "arm64")] [string] $Arch,
    [Parameter(Mandatory = $true)] [string] $Out,
    [string] $IdentityName = $(if ($env:MSIX_IDENTITY_NAME) { $env:MSIX_IDENTITY_NAME } else { "Spraakie.Spraakie" }),
    [string] $Publisher = $(if ($env:MSIX_PUBLISHER) { $env:MSIX_PUBLISHER } else { "CN=Spraakie" }),
    [string] $PublisherDisplayName = $(if ($env:MSIX_PUBLISHER_DISPLAY_NAME) { $env:MSIX_PUBLISHER_DISPLAY_NAME } else { "Spraakie" })
)
$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

# MSIX versions have four numeric parts; the last must be 0 for the Store.
$parts = ($Version -split "[.-]")[0..2] | ForEach-Object { [int]$_ }
$msixVersion = "{0}.{1}.{2}.0" -f $parts[0], $parts[1], $parts[2]

$stage = Join-Path $env:RUNNER_TEMP "msix-stage"
if (-not $env:RUNNER_TEMP) { $stage = Join-Path ([System.IO.Path]::GetTempPath()) "msix-stage" }
Remove-Item -Recurse -Force $stage -ErrorAction SilentlyContinue
Copy-Item -Recurse $AppDir $stage
New-Item -ItemType Directory -Force (Join-Path $stage "Assets") | Out-Null
Copy-Item (Join-Path $here "Assets\*") (Join-Path $stage "Assets")

$manifest = Get-Content -Raw (Join-Path $here "AppxManifest.xml")
$manifest = $manifest.Replace("@IDENTITY_NAME@", $IdentityName).Replace("@PUBLISHER@", $Publisher)
$manifest = $manifest.Replace("@PUBLISHER_DISPLAY_NAME@", $PublisherDisplayName)
$manifest = $manifest.Replace("@VERSION@", $msixVersion).Replace("@ARCH@", $Arch)
Set-Content -Path (Join-Path $stage "AppxManifest.xml") -Value $manifest -Encoding UTF8

$sdk = Get-ChildItem "C:\Program Files (x86)\Windows Kits\10\bin\*\x64\makeappx.exe" | Sort-Object FullName -Descending | Select-Object -First 1
if (-not $sdk) { throw "makeappx.exe not found (Windows SDK)" }
& $sdk.FullName pack /o /d $stage /p $Out
if ($LASTEXITCODE -ne 0) { throw "makeappx failed" }
Write-Host "Created $Out (version $msixVersion, $Arch)"
