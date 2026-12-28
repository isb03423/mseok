param(
    [int]$AiPort = 8090,
    [switch]$Reload,
    [switch]$NoGui
)

$ErrorActionPreference = 'Stop'
$aiRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (-not (Test-Path -LiteralPath (Join-Path $aiRoot '.env'))) {
    throw 'Missing .env file. See README.md for the required settings.'
}

$busy = Get-NetTCPConnection -State Listen -LocalPort $AiPort -ErrorAction SilentlyContinue
if ($busy) {
    throw "Port $AiPort is already in use. Stop the existing service first."
}

Push-Location $aiRoot
try {
    $env:PLATE_MODELS_ENABLED = '1'
    $aiArgs = @(
        'run', '--locked', '--extra', 'plate', '--env-file', '.env'
    )
    if ($NoGui -or $Reload) {
        $aiArgs += 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', "$AiPort", '--no-access-log'
    } else {
        $aiArgs += 'python', '-m', 'scripts.local_ai', "$AiPort"
    }
    if ($Reload) {
        $aiArgs += '--reload'
    }
    uv @aiArgs
    if ($LASTEXITCODE -ne 0) {
        throw 'AI server exited with an error.'
    }
} finally {
    Pop-Location
}
