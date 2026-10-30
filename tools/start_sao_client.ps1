param([switch]$CheckOnly, [string]$JavaPath = 'D:\Java\jdk-17\bin\java.exe')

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
$gameJava = [System.IO.Path]::GetFullPath($JavaPath)
if (-not (Test-Path -LiteralPath $gameJava -PathType Leaf) -or [System.IO.Path]::GetFileName($gameJava) -notin @('java.exe', 'javaw.exe')) {
    throw '指定的 Java 可执行文件不存在。'
}
$releaseFile = Join-Path (Split-Path -Parent (Split-Path -Parent $gameJava)) 'release'
if (-not (Test-Path -LiteralPath $releaseFile) -or (Get-Content -LiteralPath $releaseFile -Raw) -notmatch '(?m)^JAVA_VERSION="17(?:\.|"|-)') {
    throw 'SAO-0.8 启动入口只接受已安装的 Java 17。'
}
$javaCommands = [regex]::Matches($cacheText, '(?im)^[ \t]*@?[ \t]*(?<exe>"[^"\r\n]+\\javaw?\.exe"|[A-Za-z]:[^\s"\r\n]+\\javaw?\.exe)(?=[ \t])')
if ($javaCommands.Count -ne 1) { throw '无法唯一识别 PCL 缓存中的 Java 启动行，未修改缓存。' }
$cachedJava = $javaCommands[0].Groups['exe'].Value.Trim('"')
$running = @(Get-Process java,javaw -ErrorAction SilentlyContinue)
if ($CheckOnly) {
    [pscustomobject]@{ Instance = $version; CacheValid = $true; JavaProcesses = $running.Count; JavaExecutable = $gameJava; CachedJava = $cachedJava; CanStart = ($running.Count -eq 0) }
    return
}
if ($running.Count -gt 0) { throw '检测到 Java/游戏进程，已避免重复启动。' }
# Patch only the executable token in PCL's own cache. Authentication stays in that cache.
if ($cachedJava -ine $gameJava) {
    $token = $javaCommands[0].Groups['exe']
    $patchedText = $cacheText.Substring(0, $token.Index) + '"' + $gameJava + '"' + $cacheText.Substring($token.Index + $token.Length)
    $patchedBytes = [System.Text.Encoding]::UTF8.GetBytes($patchedText)
    $stream = [System.IO.File]::Open($launcherCache, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
    try {
        $currentBytes = [byte[]]::new($stream.Length)
        $readCount = $stream.Read($currentBytes, 0, $currentBytes.Length)
        if ($readCount -ne $cacheBytes.Length -or [Convert]::ToBase64String($currentBytes) -ne [Convert]::ToBase64String($cacheBytes)) {
            throw 'PCL 缓存已发生变化，未修改，请重试。'
        }
        $stream.Position = 0; $stream.Write($patchedBytes, 0, $patchedBytes.Length); $stream.SetLength($patchedBytes.Length); $stream.Flush($true)
    } finally { $stream.Dispose() }
    # Record paths only: never put the launch command or credentials into the repository.
    $runtimeLogRoot = Join-Path $projectRoot 'logs'
    [System.IO.Directory]::CreateDirectory($runtimeLogRoot) | Out-Null
    [pscustomobject]@{ Before = $cachedJava; After = $gameJava; Cache = $launcherCache; Date = (Get-Date -Format o) } |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeLogRoot ('sao-java-switch-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')) -Encoding UTF8
}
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
[pscustomobject]@{ Instance = $version; LauncherProcessId = $process.Id; JavaExecutable = $gameJava; Started = $true }
