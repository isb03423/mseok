param(
    [string]$GpsLog = (Join-Path $env:USERPROFILE 'Downloads/gps_log.csv')
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
& .\Initialize-Demo.ps1
$compose = @('compose', '--env-file', '.env.demo', '-p', 'bionex-demo', '-f', 'compose.yaml', '-f', 'compose.demo.yaml')
& docker @compose config --quiet
if ($LASTEXITCODE -ne 0) { throw '시연 Compose 설정을 확인해 주세요.' }
& docker @compose up -d --build
if ($LASTEXITCODE -ne 0) { throw '시연 컨테이너 빌드 또는 시작에 실패했습니다.' }
& .\Seed-Demo.ps1 -GpsLog $GpsLog
& docker @compose ps
Write-Host '시연 주소: https://localhost'
