# Run from the repository root after :desktop:createDistributable.
param([Parameter(Mandatory)][ValidateSet('x64', 'arm64')][string]$Arch)
$ErrorActionPreference = 'Stop'
$buildDir = Resolve-Path 'android/desktop/build/compose/binaries/main'
$appDir = Join-Path $buildDir 'app/Temu3Code'
$prefix = "Temu3Code-windows-$Arch"

# The preview bridge is a managed AnyCPU executable on both Windows architectures.
if (-not (Test-Path -PathType Leaf (Join-Path $appDir 'app/resources/Temu3CodePreviewPipe.exe'))) {
    throw 'Missing HTML preview bridge.'
}

# Check the actual PE headers. A native runner can still have an emulated x64 JDK.
$expectedMachine = if ($Arch -eq 'arm64') { 0xAA64 } else { 0x8664 }
$binaries = @('Temu3Code.exe', 'runtime/bin/server/jvm.dll', "app/skiko-windows-$Arch.dll",
              "app/skiko-platform-windows-$Arch.dll", "app/skiko-ganesh-windows-$Arch.dll")
if ($Arch -eq 'x64') {
    $binaries += 'app/resources/PresentMon.exe'
    if (-not (Test-Path (Join-Path $appDir 'app/resources/PresentMon-LICENSE.txt'))) { throw 'Missing PresentMon license.' }
}
foreach ($file in $binaries) {
    $reader = [IO.BinaryReader]::new([IO.File]::OpenRead((Join-Path $appDir $file)))
    try {
        $reader.BaseStream.Position = 0x3C
        $reader.BaseStream.Position = $reader.ReadUInt32()
        if ($reader.ReadUInt32() -ne 0x4550 -or $reader.ReadUInt16() -ne $expectedMachine) {
            throw "$file is not a native $Arch Windows binary."
        }
    } finally {
        $reader.Dispose()
    }
}

if ($Arch -eq 'arm64') {
    # JDK 21 jpackage hardcodes -arch x64 for all 64-bit MSIs. Package its native
    # ARM64 app image directly with WiX and take the version from that same image.
    [xml]$metadata = Get-Content (Join-Path $appDir 'app/.jpackage.xml') -Raw
    $version = $metadata.'jpackage-state'.'app-version'
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Missing or invalid app image version.' }
    $tools = Join-Path $env:RUNNER_TEMP 'temu3code-wix'
    dotnet tool install wix --version 5.0.2 --tool-path $tools --allow-roll-forward
    if ($LASTEXITCODE) { throw 'WiX installation failed.' }
    & "$tools\wix.exe" build "$PSScriptRoot\windows-arm64.wxs" -arch arm64 -d "AppDir=$appDir" -d "Version=$version" -o "$prefix.msi"
    if ($LASTEXITCODE) { throw 'ARM64 MSI build failed.' }
} else {
    $msi = @(Get-ChildItem (Join-Path $buildDir 'msi') -Filter '*.msi' -File)
    if ($msi.Count -ne 1) { throw 'Expected exactly one x64 MSI from jpackage.' }
    Copy-Item $msi[0].FullName "$prefix.msi" -Force
}

# Include hidden files and preserve the exact same tree as the installer.
[IO.Compression.ZipFile]::CreateFromDirectory($appDir, "$PWD\$prefix-portable.zip")
