[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?$')]
    [string] $VersionName,

    [Nullable[int]] $VersionCode
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$gradleFile = Join-Path $repo 'app/build.gradle.kts'

if (-not (Test-Path -LiteralPath $gradleFile -PathType Leaf)) {
    throw "找不到版本配置文件：$gradleFile"
}

$bytes = [IO.File]::ReadAllBytes($gradleFile)
$hasUtf8Bom = $bytes.Length -ge 3 -and
    $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF
$encoding = [Text.UTF8Encoding]::new($hasUtf8Bom)
$text = $encoding.GetString($bytes)

$codeMatch = [regex]::Match($text, '(?m)^([ \t]*versionCode[ \t]*=[ \t]*)(\d+)([ \t]*\r?)$')
$nameMatch = [regex]::Match($text, '(?m)^([ \t]*versionName[ \t]*=[ \t]*)"([^"]+)"([ \t]*\r?)$')
if (-not $codeMatch.Success -or -not $nameMatch.Success) {
    throw '无法在 app/build.gradle.kts 中唯一定位 versionCode 或 versionName。'
}

$oldVersionCode = [int]$codeMatch.Groups[2].Value
$newVersionCode = if ($null -eq $VersionCode) { $oldVersionCode + 1 } else { $VersionCode.Value }
if ($newVersionCode -le $oldVersionCode) {
    throw "新 versionCode 必须大于当前值 $oldVersionCode。"
}

$newText = $codeMatch.Result('${1}' + $newVersionCode + '${3}')
$newText = $text.Remove($codeMatch.Index, $codeMatch.Length).Insert($codeMatch.Index, $newText)
$nameMatchAfterCode = [regex]::Match($newText, '(?m)^([ \t]*versionName[ \t]*=[ \t]*)"([^"]+)"([ \t]*\r?)$')
$newNameText = $nameMatchAfterCode.Result('${1}"' + $VersionName + '"${3}')
$newText = $newText.Remove($nameMatchAfterCode.Index, $nameMatchAfterCode.Length).Insert($nameMatchAfterCode.Index, $newNameText)

if (-not $PSCmdlet.ShouldProcess($gradleFile, "更新为 versionName $VersionName / versionCode $newVersionCode")) {
    return
}

[IO.File]::WriteAllText($gradleFile, $newText, $encoding)
Write-Output "版本号已更新：$oldVersionCode / $($nameMatch.Groups[2].Value) -> $newVersionCode / $VersionName"
Write-Output "仅修改本地文件：$gradleFile"
