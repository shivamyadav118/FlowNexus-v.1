# ============================================================
#  FlowNexus — Start Docker PostgreSQL
#  Usage: .\start-postgres.ps1
#
#  Starts (or restarts) the flownexus-postgres Docker container.
#  Passes the root .env so POSTGRES_PASSWORD is correctly applied.
#  Existing volume data is preserved.
# ============================================================

$root        = $PSScriptRoot
$envFile     = Join-Path $root ".env"
$composeFile = Join-Path $root "infra\docker-compose.yml"

if (-not (Test-Path $envFile)) {
    Write-Error "Missing .env file at $envFile"
    exit 1
}

if (-not (Test-Path $composeFile)) {
    Write-Error "Missing docker-compose.yml at $composeFile"
    exit 1
}

Write-Host "Starting flownexus-postgres ..." -ForegroundColor Cyan

docker compose --env-file $envFile -f $composeFile up -d postgres

if ($LASTEXITCODE -ne 0) {
    Write-Error "docker compose failed (exit $LASTEXITCODE)"
    exit $LASTEXITCODE
}

Write-Host ""
Write-Host "Waiting for PostgreSQL to become healthy ..." -ForegroundColor Cyan
$retries = 12
for ($i = 0; $i -lt $retries; $i++) {
    $health = docker inspect --format "{{.State.Health.Status}}" flownexus-postgres 2>$null
    if ($health -eq "healthy") {
        Write-Host "  PostgreSQL is healthy." -ForegroundColor Green
        break
    }
    Write-Host "  ($($i+1)/$retries) status=$health — waiting 5 s ..."
    Start-Sleep -Seconds 5
}

Write-Host ""
Write-Host "Container status:" -ForegroundColor Cyan
docker ps --filter "name=flownexus-postgres" --format "table {{.Names}}\t{{.Status}}\t{{.Ports}}"
