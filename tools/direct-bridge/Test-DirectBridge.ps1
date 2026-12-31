#requires -Version 7.2
# Run in a disposable output directory. Only the authenticated Steam carrier
# is simulated. The real launcher tunnel, agent and pinned e4steam class run.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Adapter,
    [Parameter(Mandatory)][string]$Launcher,
    [Parameter(Mandatory)][string]$Log4jApi,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$Java = "java",
    [switch]$Legacy,
    [switch]$Telemetry,
    [string]$NoticeAgent,
    [string]$ManagedCache
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$root = [IO.Path]::GetFullPath($OutputDirectory)
[void][IO.Directory]::CreateDirectory($root)
$catalog = Get-Content -Raw -LiteralPath "$PSScriptRoot/../../data/steam-components.json" | ConvertFrom-Json
$launcherPath = (Get-Item -LiteralPath $Launcher).FullName
$log4jPath = (Get-Item -LiteralPath $Log4jApi).FullName
$adapterPath = (Get-Item -LiteralPath $Adapter).FullName
if ($NoticeAgent) {
    $notice = (Get-Item -LiteralPath $NoticeAgent).FullName
    $dir = Join-Path $root ("notice-" + [Guid]::NewGuid().ToString("N"))
    [void][IO.Directory]::CreateDirectory($dir)
    & javac --release 8 -Xlint:-options -proc:none -d $dir "$PSScriptRoot/NoticeTrafficChecks.java"
    if ($LASTEXITCODE) {throw 'Could not compile the notice worker check'}
    & $Java '-Xverify:all' "-Djava.io.tmpdir=$dir" "-javaagent:$notice" "-javaagent:$adapterPath" `
        "-Dlanminecraft.notice.directory=$dir" '-Dminecraft.portable.identity.enabled=true' `
        '-Dlanminecraft.telemetry=true' -cp $dir NoticeTrafficChecks
    if ($LASTEXITCODE) { throw 'Notice worker demand test failed' }
}
$compiled = $false
$builds = if ($Legacy) {$catalog.java8Builds} else {$catalog.builds}
if (!$builds) {throw 'No pinned Steam builds'}
foreach ($build in $builds) {
    $file = if ($ManagedCache) {Join-Path $ManagedCache "$($build.cacheFileId)/$($build.fileName)"}
    if ($Legacy -and $ManagedCache -and !(Test-Path -LiteralPath $file)) {
        $file = Join-Path $ManagedCache $build.fileName
    }
    if (!$file -or !(Test-Path -LiteralPath $file -PathType Leaf) -or
        (Get-FileHash $file).Hash -ne $build.sha256) {
        $file = Join-Path $root "$($build.sha256).jar"
        if (!(Test-Path -LiteralPath $file)) {
            Invoke-WebRequest -Uri $build.downloadUrl -OutFile $file -MaximumRetryCount 2
        }
    }
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $build.sha256) {
        throw "Wrong e4steam SHA256 for $($build.fileName)"
    }
    Write-Host $build.fileName
    if (!$compiled) {
        & javac --release 8 -Xlint:-options -proc:none -cp $file -d "$root/mock" "$PSScriptRoot/SteamRuntime.java" "$PSScriptRoot/TrafficChecks.java"
        if ($LASTEXITCODE) { throw 'Could not compile the Steam dispatch fixture' }
        & javac --release 8 -Xlint:-options -proc:none -cp $file -d "$root/queue" "$PSScriptRoot/RuntimeQueue.java"
        if ($LASTEXITCODE) { throw 'Could not compile the Steam dispatch fixture' }
        $compiled = $true
    }
    $options = @("-Dlanminecraft.telemetry=$Telemetry", '-Xverify:all', "-Djava.io.tmpdir=$root", "-javaagent:$adapterPath",
        '-Dminecraft.portable.identity.enabled=true', '-cp')
    $mock = "$root/mock;$file;$log4jPath"
    $real = "$root/queue;$file;$log4jPath"
    & $Java @options $mock link.e4steam.steam.SteamRuntime
    if ($LASTEXITCODE) { throw "Unmodified Steam failed for $($build.fileName)" }
    & $Java @options $mock "-Dlanminecraft.packHash=$('a'*64)" '-Dlanminecraft.route=QA' '-Dlanminecraft.bind=127.0.0.1' `
        "-Dlanminecraft.exe=$launcherPath" link.e4steam.steam.SteamRuntime
    if ($LASTEXITCODE) { throw "Hybrid bridge failed for $($build.fileName)" }
    & $Java @options $real '-Dlanminecraft.route=QA' '-Dlanminecraft.bind=127.0.0.1' `
        "-Dlanminecraft.exe=$launcherPath" link.e4steam.steam.RuntimeQueue
    if ($LASTEXITCODE) { throw "Real queue failed for $($build.fileName)" }
}
