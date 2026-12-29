$ErrorActionPreference = 'Stop'
$updater = Join-Path $PSScriptRoot 'Add_Weekly_Report.ps1'
$source = [IO.File]::ReadAllText($updater)
$marker = '$manifest = @' + [string][char]39
$start = $source.IndexOf($marker) + $marker.Length
$end = $source.IndexOf("'@ | ConvertFrom-Json", $start)
if ($start -lt $marker.Length -or $end -le $start) { throw 'Updater manifest was not found.' }
$files = $source.Substring($start, $end - $start).Trim() | ConvertFrom-Json
$fixture = Join-Path ([IO.Path]::GetTempPath()) ('Cafe project ' + [Guid]::NewGuid().ToString('N'))
$utf8 = [Text.UTF8Encoding]::new($false)
$oldLocation = Get-Location
try {
    [IO.Directory]::CreateDirectory((Join-Path $fixture 'backend')) | Out-Null
    [IO.File]::WriteAllText((Join-Path $fixture 'backend/pom.xml'), '<project/>', $utf8)
    foreach ($file in $files) {
        if ($null -ne $file.original) {
            $path = Join-Path $fixture $file.path
            [IO.Directory]::CreateDirectory((Split-Path -Parent $path)) | Out-Null
            [IO.File]::WriteAllText($path, $file.original.Replace("`n", "`r`n"), $utf8)
        }
    }
    Set-Location (Join-Path $fixture 'frontend')
    & $updater
    foreach ($file in $files) {
        if ([IO.File]::ReadAllText((Join-Path $fixture $file.path)) -cne $file.text) {
            throw "Incorrect update: $($file.path)"
        }
    }
    & $updater
    $existing = @($files | Where-Object { $null -ne $_.original })
    $first = Join-Path $fixture $existing[0].path
    $conflict = Join-Path $fixture $existing[1].path
    [IO.File]::WriteAllText($first, $existing[0].original, $utf8)
    [IO.File]::WriteAllText($conflict, 'Keep local changes', $utf8)
    $rejected = $false
    try { & $updater } catch {
        if ($_.Exception.Message -notlike '*No files changed*') { throw }
        $rejected = $true
    }
    if (!$rejected) { throw 'A conflicting file was overwritten.' }
    if ([IO.File]::ReadAllText($first) -cne $existing[0].original) { throw 'Partial update happened before conflict rejection.' }
    if ([IO.File]::ReadAllText($conflict) -cne 'Keep local changes') { throw 'Local work was changed.' }
    Write-Host 'PASS: updater handles CRLF, spaces, frontend working directory, repeated runs and conflict preflight.'
} finally {
    Set-Location $oldLocation
    if (Test-Path -LiteralPath $fixture) { Remove-Item -LiteralPath $fixture -Recurse -Force }
}
