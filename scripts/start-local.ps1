$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw 'Install and start Docker Desktop with Linux containers.'
}
if (-not (Test-Path '.env')) {
    $lines = Get-Content '.env.example'
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $lines = foreach ($line in $lines) {
            if ($line -match '^([A-Z_]+PASSWORD)=$') {
                $key = $Matches[1]
                $bytes = New-Object byte[] 24
                $rng.GetBytes($bytes)
                $key + '=' + ([BitConverter]::ToString($bytes)).Replace('-', '')
            } else { $line }
        }
        [IO.File]::WriteAllLines((Join-Path (Get-Location) '.env'), [string[]]$lines)
    } finally { $rng.Dispose() }
}
docker compose up --build -d
if ($LASTEXITCODE -ne 0) {throw 'Compose failed. Run docker compose logs to see the error.'}
$portLine = Get-Content '.env' | Where-Object { $_ -match '^LOCAL_PORT=[0-9]+$' } | Select-Object -First 1
$port = if ($portLine) {$portLine.Split('=')[1]} else {'8080'}
$url = "http://localhost:$port"
for ($i = 0; $i -lt 60; $i++) {
    try { $state = Invoke-RestMethod "$url/api/ready" -TimeoutSec 2; if ($state.ready) { Start-Process $url; exit 0 } } catch {}
    Start-Sleep -Seconds 2
}
throw 'Startup is taking longer. Check docker compose logs shop.'
