# ============================================================
#  FlowNexus — API Launcher (Windows / PowerShell)
#  Usage: .\run-api.ps1
#
#  What it does:
#    1. Loads every KEY=VALUE line from the root .env file
#       into the current process environment.
#    2. Strips surrounding quotes from values.
#    3. Skips blank lines and comment lines (# ...).
#    4. Runs: mvn spring-boot:run  inside apps/api
#
#  Requirements:
#    - Docker Desktop running with the flownexus-postgres
#      container already started (see start-postgres.ps1).
#    - Maven on PATH (or use the mvnw wrapper).
# ============================================================

$envFile = Join-Path $PSScriptRoot ".env"

if (-not (Test-Path $envFile)) {
    Write-Error "Missing .env file at $envFile"
    exit 1
}

Write-Host "Loading environment from $envFile ..." -ForegroundColor Cyan

Get-Content $envFile | ForEach-Object {
    $line = $_.Trim()
    # Skip blank lines and comments
    if ($line -eq "" -or $line.StartsWith("#")) { return }

    $eqIdx = $line.IndexOf('=')
    if ($eqIdx -lt 1) { return }

    $key   = $line.Substring(0, $eqIdx).Trim()
    $value = $line.Substring($eqIdx + 1).Trim()

    # Strip surrounding double-quotes
    if ($value.StartsWith('"') -and $value.EndsWith('"')) {
        $value = $value.Substring(1, $value.Length - 2)
    }

    [System.Environment]::SetEnvironmentVariable($key, $value, "Process")
    Write-Host "  Loaded: $key" -ForegroundColor DarkGray
}

Write-Host ""
Write-Host "Starting FlowNexus API (mvn spring-boot:run) ..." -ForegroundColor Cyan
Write-Host "  DB URL : $env:FLOW_NEXUS_DB_URL"
Write-Host "  DB User: $env:FLOW_NEXUS_DB_USER"
Write-Host ""

Push-Location (Join-Path $PSScriptRoot "apps\api")
try {
    mvn spring-boot:run
} finally {
    Pop-Location
}
