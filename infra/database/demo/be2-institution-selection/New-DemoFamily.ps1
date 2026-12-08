param(
    [string]$MySql = 'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe',
    [string]$Settings = "$env:LOCALAPPDATA/WooriLocal/integrated/db-settings.json"
)

$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $MySql)) { throw 'The MySQL client was not found. Pass its location with -MySql.' }
if (!(Test-Path -LiteralPath $Settings)) { throw 'The local demo DB settings were not found. Start the local demo environment first.' }

$seedFamily = 'd2be2612-0000-4000-8000-000000000001'
$seedMother = 'd2be2612-0000-4000-8000-000000000011'
$ids = @{}
$seed = Get-Content -LiteralPath (Join-Path $PSScriptRoot '02-service-family.sql') -Raw -Encoding utf8
$sql = [regex]::Replace($seed, 'd2be2612-0000-4000-8000-0000000000[0-9]{2}', {
    param($match)
    if (!$ids.ContainsKey($match.Value)) { $ids[$match.Value] = [guid]::NewGuid().ToString() }
    $ids[$match.Value]
})
$familyId = $ids[$seedFamily]
$motherId = $ids[$seedMother]
if (!$familyId -or !$motherId) { throw 'The demo seed IDs could not be found.' }

$emailPrefix = 'flow-' + $familyId.Substring(0, 8)
$motherEmail = "$emailPrefix-mom@example.test"
$dadEmail = "$emailPrefix-dad@example.test"
$sql = $sql.Replace("'mom@example.test'", "'$motherEmail'")
$sql = $sql.Replace("'dad@example.test'", "'$dadEmail'")
$previousPassword = $env:MYSQL_PWD
try {
    $env:MYSQL_PWD = (Get-Content -LiteralPath $Settings -Raw | ConvertFrom-Json).Service
    $OutputEncoding = [Text.UTF8Encoding]::new($false)
    $sql | & $MySql --protocol=TCP --host=127.0.0.1 --port=43374 --default-character-set=utf8mb4 --user=woori woori_child_asset_be24_flow
    if ($LASTEXITCODE -ne 0) { throw 'The demo family could not be created.' }
} finally {
    $env:MYSQL_PWD = $previousPassword
}

[pscustomobject]@{
    StartUrl = "http://127.0.0.1:45194/?be2=live&family=$familyId&guardian=$motherId"
    DadEmail = $dadEmail
}
