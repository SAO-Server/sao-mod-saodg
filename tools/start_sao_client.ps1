param([switch]$CheckOnly)

$ErrorActionPreference = 'Stop'
$clientRoot = 'D:\Minecraft\.minecraft\versions\SAO-0.8'
$launcherCache = 'D:\Minecraft\win-x64\PCL\LatestLaunch.bat'
$projectRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath $launcherCache -PathType Leaf)) {
    throw 'PCL 尚未生成启动缓存，请先在 PCL 登录并启动 SAO-0.8 一次。'
}
# Inspect only the instance identity. Never print or copy the launcher command/authentication arguments.
$cacheBytes = [System.IO.File]::ReadAllBytes($launcherCache)
$cacheText = [System.Text.Encoding]::UTF8.GetString($cacheBytes)
$versionMatch = [regex]::Match($cacheText, '--version\s+(?:"([^"]+)"|(\S+))')
$directoryMatch = [regex]::Match($cacheText, '--gameDir\s+(?:"([^"]+)"|(\S+))')
$version = if ($versionMatch.Groups[1].Success) { $versionMatch.Groups[1].Value } else { $versionMatch.Groups[2].Value }
$directory = if ($directoryMatch.Groups[1].Success) { $directoryMatch.Groups[1].Value } else { $directoryMatch.Groups[2].Value }
if ($version -ne 'SAO-0.8' -or [System.IO.Path]::GetFullPath($directory).TrimEnd('\') -ne $clientRoot) {
    throw 'PCL 缓存指向其他实例，已停止。请在 PCL 重新选择并启动 SAO-0.8 来刷新缓存。'
}
$workaround = '-XX:CompileCommand=exclude,jdk.internal.math.FloatingDecimal$ASCIIToBinaryBuffer::floatValue'
$description = Get-Content -LiteralPath (Join-Path $clientRoot 'SAO-0.8.json') -Raw | ConvertFrom-Json
if ($description.arguments.jvm -contains $workaround -and -not $cacheText.Contains($workaround)) {
    throw '启动缓存尚未包含当前 JVM 修复参数，请先通过 PCL 刷新一次启动缓存。'
}
if (-not [regex]::IsMatch($cacheText, '(?im)^@?echo\s+off\s*$')) { throw '启动缓存没有关闭命令回显，已停止以避免输出账号参数。' }
$running = @(Get-Process java,javaw -ErrorAction SilentlyContinue)
if ($CheckOnly) {
    [pscustomobject]@{ Instance = $version; CacheValid = $true; JavaProcesses = $running.Count; CanStart = ($running.Count -eq 0) }
    return
}
if ($running.Count -gt 0) { throw '检测到 Java/游戏进程，已避免重复启动。' }
$cacheHash = (Get-FileHash -LiteralPath $launcherCache -Algorithm SHA256).Hash
$logRoot = Join-Path $projectRoot 'logs'
[System.IO.Directory]::CreateDirectory($logRoot) | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$stdout = Join-Path $logRoot "sao-client-script-$stamp.stdout.log"
$stderr = Join-Path $logRoot "sao-client-script-$stamp.stderr.log"
if ((Get-FileHash -LiteralPath $launcherCache -Algorithm SHA256).Hash -ne $cacheHash) { throw 'PCL 缓存刚刚发生变化，请重试。' }
# /q suppresses command echo; NUL avoids leaving the cache's final pause waiting forever.
$commandArguments = '/d /q /c ""' + $launcherCache + '" < NUL"'
$process = Start-Process -FilePath $env:ComSpec -ArgumentList $commandArguments -WorkingDirectory $clientRoot -WindowStyle Hidden `
    -RedirectStandardOutput $stdout -RedirectStandardError $stderr -PassThru
[pscustomobject]@{ Instance = $version; LauncherProcessId = $process.Id; Started = $true }
