param(
    [string]$JarPath = '',
    [string]$RobotoFontDirectory = ''
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$sourceRoot = [IO.Path]::GetFullPath((Split-Path -Parent $PSCommandPath))
$programRoot = [IO.Path]::GetFullPath((Split-Path -Parent $sourceRoot))
if ([string]::IsNullOrWhiteSpace($JarPath)) { $JarPath = Join-Path $programRoot 'Build\NoticeOverlay\launcher-notice-overlay.jar' }
$JarPath = [IO.Path]::GetFullPath($JarPath)
$buildRoot = Split-Path -Parent $JarPath
$buildPrefix = $buildRoot.TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
$scratch = [IO.Path]::GetFullPath((Join-Path $buildRoot ('test-' + [Guid]::NewGuid().ToString('N'))))
if (-not $scratch.StartsWith($buildPrefix, [StringComparison]::OrdinalIgnoreCase)) { throw 'Notice scratch escaped its output directory.' }
$toolTemporary = Join-Path $scratch 'temp'
$toolProfile = Join-Path $scratch 'profile'
$toolRoaming = Join-Path $toolProfile 'AppData\Roaming'
$toolLocal = Join-Path $toolProfile 'AppData\Local'
$originalEnvironment = @{}
foreach ($name in @('TEMP', 'TMP', 'USERPROFILE', 'APPDATA', 'LOCALAPPDATA')) {
    $originalEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
New-Item -ItemType Directory -Path $scratch, $toolTemporary, $toolRoaming, $toolLocal -Force | Out-Null
[Environment]::SetEnvironmentVariable('TEMP', $toolTemporary, 'Process')
[Environment]::SetEnvironmentVariable('TMP', $toolTemporary, 'Process')
[Environment]::SetEnvironmentVariable('USERPROFILE', $toolProfile, 'Process')
[Environment]::SetEnvironmentVariable('APPDATA', $toolRoaming, 'Process')
[Environment]::SetEnvironmentVariable('LOCALAPPDATA', $toolLocal, 'Process')
& (Join-Path $sourceRoot 'Build-NoticeOverlay.ps1') -OutputPath $JarPath
$jarWriteTime = (Get-Item -LiteralPath $JarPath).LastWriteTimeUtc
& (Join-Path $sourceRoot 'Build-NoticeOverlay.ps1') -OutputPath $JarPath
if ((Get-Item -LiteralPath $JarPath).LastWriteTimeUtc -ne $jarWriteTime) { throw 'Unchanged agent was rebuilt.' }
$hooksPath = Join-Path $scratch 'portable-notice-hooks.jar'
$directPath = Join-Path $scratch 'portable-direct-agent.jar'
$directHooks = Join-Path $scratch 'portable-direct-hooks.jar'
function Assert-Java8Classes($archive) {
    foreach ($entry in $archive.Entries) {
        if (-not $entry.FullName.EndsWith('.class')) { continue }
        $stream = $entry.Open()
        try {
            $header = New-Object byte[] 8
            if ($stream.Read($header, 0, 8) -ne 8 -or $header[0] -ne 0xca -or $header[1] -ne 0xfe) {
                throw "Invalid class header: $($entry.FullName)"
            }
            $major = ([int]$header[6] * 256) + $header[7]
            if ($major -gt 52) { throw "Class needs newer than Java8: $($entry.FullName) major=$major" }
        } finally { $stream.Dispose() }
    }
}
$archive = [IO.Compression.ZipFile]::OpenRead($JarPath)
try {
    Assert-Java8Classes $archive
    if ($archive.GetEntry('org/objectweb/asm/ClassReader.class')) { throw 'Public ASM leaked onto the system class path.' }
    if (-not $archive.GetEntry('minecraft/portable/notice/internal/asm/ClassReader.class')) { throw 'Private notice ASM missing.' }
    if ($archive.GetEntry('minecraft/portable/notice/PortableNoticeHooks.class')) { throw 'Hooks leaked onto system class path.' }
    $hooks = $archive.GetEntry('portable-notice-hooks.jar')
    if (-not $hooks) { throw 'Nested hooks missing.' }
    [IO.Compression.ZipFileExtensions]::ExtractToFile($hooks, $hooksPath, $true)
    [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('portable-direct-agent.jar'), $directPath, $true)
} finally { $archive.Dispose() }
$archive = [IO.Compression.ZipFile]::OpenRead($directPath)
try {
    Assert-Java8Classes $archive
    if ($archive.GetEntry('org/objectweb/asm/ClassReader.class')) { throw 'Public ASM in direct agent.' }
    [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('portable-direct-hooks.jar'), $directHooks, $true)
} finally { $archive.Dispose() }
$archive = [IO.Compression.ZipFile]::OpenRead($directHooks)
try {
    Assert-Java8Classes $archive
    if (@($archive.Entries | Where-Object { $_.FullName -like '*/asm/*' }).Count) { throw 'ASM in direct bootstrap hooks.' }
} finally { $archive.Dispose() }
$archive = [IO.Compression.ZipFile]::OpenRead($hooksPath)
try {
    Assert-Java8Classes $archive
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -like 'org/objectweb/asm/*') { throw 'ASM leaked onto bootstrap class path.' }
        if ($entry.FullName -like 'minecraft/portable/notice/internal/asm/*') { throw 'Private ASM leaked onto bootstrap class path.' }
        if ($entry.FullName -match '/PortableNotice(Agent|Transformer|WindowTransformer)(\$|\.)') { throw 'Agent leaked onto bootstrap class path.' }
    }
} finally { $archive.Dispose() }
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) { throw 'JAVA_HOME must point at a JDK for the bytecode audit.' }
$javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$probes = @(Get-ChildItem -LiteralPath (Join-Path $programRoot 'LegacyNetwork\tests') -Filter '*.java' -File | ForEach-Object FullName)
& $javac "-J-Djava.io.tmpdir=$toolTemporary" "-J-Duser.home=$toolProfile" --release 8 -Xlint:-options -encoding UTF-8 -d $scratch @probes
if ($LASTEXITCODE) { throw 'Legacy network contract fixture did not compile.' }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" -Xverify:all "-javaagent:$directPath" "-Dlanminecraft.route=Radmin VPN" -cp $scratch link.e4steam.steam.SteamLobbyManager
if ($LASTEXITCODE) { throw 'Legacy network discovery contract failed.' }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" -Xverify:all "-javaagent:$directPath" '-Dlanminecraft.route=Test' -cp $scratch link.e4steam.steam.OpenedMessageTest
if ($LASTEXITCODE) { throw 'Host chat route contract failed.' }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" -Xverify:all "-javaagent:$directPath" -cp $scratch net.minecraft.class_359
if ($LASTEXITCODE) { throw 'Legacy Fabric sharing click and hover contract failed.' }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" -Xverify:all "-javaagent:$directPath" '-Dlanminecraft.route=Test' '-Dlanminecraft.tickets=true' -cp $scratch link.e4steam.steam.SteamRuntime
if ($LASTEXITCODE) { throw 'Steam ticket contract failed.' }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" -Xverify:all "-javaagent:$directPath" '-Dlanminecraft.telemetry=true' -cp $scratch net.minecraft.server.MinecraftServer
if ($LASTEXITCODE) { throw 'Tick telemetry contract failed.' }
$libRoot = Join-Path $programRoot 'IdentityAdapters\Common\lib'
$classPath = @($JarPath, $hooksPath,
    (Join-Path $libRoot 'asm-9.8.jar'),
    (Join-Path $libRoot 'asm-tree-9.8.jar')) -join [IO.Path]::PathSeparator
& $javac "-J-Djava.io.tmpdir=$toolTemporary" "-J-Duser.home=$toolProfile" --release 8 -Xlint:-options -encoding UTF-8 -cp $classPath -d $scratch (Join-Path $sourceRoot 'tests\TransformerAudit.java')
if ($LASTEXITCODE -ne 0) { throw 'Presentation audit did not compile.' }
$fontArguments = @($scratch)
if ($RobotoFontDirectory) { $fontArguments += (Resolve-Path -LiteralPath $RobotoFontDirectory).Path }
& $java "-Djava.io.tmpdir=$toolTemporary" "-Duser.home=$toolProfile" "-Djava.awt.headless=true" -cp ($scratch + [IO.Path]::PathSeparator + $classPath) minecraft.portable.notice.TransformerAudit @fontArguments
if ($LASTEXITCODE -ne 0) { throw 'Presentation audit failed.' }
Write-Host 'Notice agent packaging, Java8 floor, unchanged build and bytecode contracts passed.'
} finally {
    foreach ($name in $originalEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $originalEnvironment[$name], 'Process')
    }
    if (Test-Path -LiteralPath $scratch -PathType Container) {
        if (-not [IO.Path]::GetFullPath($scratch).StartsWith($buildPrefix, [StringComparison]::OrdinalIgnoreCase)) {
            throw 'Notice audit cleanup escaped its output directory.'
        }
        if (@(Get-ChildItem -LiteralPath $scratch -Recurse -Force |
            Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) {
            throw 'Linked notice audit output must be inspected before cleanup.'
        }
        Remove-Item -LiteralPath $scratch -Recurse -Force
    }
}
