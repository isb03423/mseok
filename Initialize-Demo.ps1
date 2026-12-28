$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path -LiteralPath '.env.demo') {
    Write-Host '기존 .env.demo 파일을 사용합니다.'
    exit 0
}

# 독립 개발 폴더가 있으면 현재 소스를 빌드한다.
$sourceRoot = if (Test-Path '../frontend/package.json') { '..' } else { '.' }
$mapKey = ''
foreach ($path in @("$sourceRoot/frontend/.env.local", '.env.test', '.env')) {
    if (Test-Path -LiteralPath $path) {
        $line = Get-Content -LiteralPath $path | Where-Object { $_ -match '^VITE_KAKAO_MAP_APP_KEY=\S+' } |
            Select-Object -First 1
        if ($line) {
            $mapKey = $line.Substring('VITE_KAKAO_MAP_APP_KEY='.Length)
            break
        }
    }
}

# 로컬 실제 본인인증 및 공공데이터 연동 설정을 시연 환경에도 사용한다.
$external = @{}
foreach ($path in @("$sourceRoot/frontend/.env.local", "$sourceRoot/backend/.env")) {
    if (Test-Path -LiteralPath $path) {
        foreach ($line in Get-Content -LiteralPath $path) {
            if ($line -match '^(VITE_PORTONE_STORE_ID|VITE_PORTONE_CHANNEL_KEY|PORTONE_API_SECRET|MAFRA_OPEN_DATA_API_KEY)=(.*)$') {
                $external[$Matches[1]] = $Matches[2]
            }
        }
    }
}

# 기존 로컬 카메라의 영상 주소를 시연 AI에도 연결할 수 있도록 가져온다.
$cameraSource = ''
$cameraId = '1'
$aiSettingsPath = "$sourceRoot/ai-backend/.env"
if (Test-Path -LiteralPath $aiSettingsPath) {
    $aiSettings = @{}
    foreach ($line in Get-Content -LiteralPath $aiSettingsPath) {
        if ($line -match '^([^#=]+)=(.*)$') { $aiSettings[$Matches[1]] = $Matches[2] }
    }
    $cameraSource = $aiSettings['CAMERA_SOURCE_URL']
    if (-not $cameraSource) { $cameraSource = $aiSettings['CAMERA_RELAY_SOURCE_URL'] }
    if ($aiSettings['CAMERA_ID'] -match '^[1-9][0-9]*$') { $cameraId = $aiSettings['CAMERA_ID'] }
    elseif ($aiSettings['CAMERA_RELAY_CAMERA_ID'] -match '^[1-9][0-9]*$') { $cameraId = $aiSettings['CAMERA_RELAY_CAMERA_ID'] }
    if ($cameraSource -match '^https?://(localhost|127\.0\.0\.1)(:|/)') {
        $cameraSource = $cameraSource -replace '^(https?://)(localhost|127\.0\.0\.1)(?=[:/])', '${1}host.docker.internal'
    }
}

function New-DemoSecret {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
        [Convert]::ToBase64String($bytes)
    } finally {
        $generator.Dispose()
    }
}

$adminPassword = 'Demo!' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$lines = @(
    'APP_DOMAIN=localhost',
    "BIONEX_SOURCE_ROOT=$sourceRoot",
    'DB_USERNAME=mseok_demo',
    "DB_PASSWORD=$(New-DemoSecret)",
    "JWT_SECRET=$(New-DemoSecret)",
    "FIELD_SERVICE_KEY=$(New-DemoSecret)",
    "GPS_API_KEY=$(New-DemoSecret)",
    "VITE_KAKAO_MAP_APP_KEY=$mapKey",
    "VITE_PORTONE_STORE_ID=$($external['VITE_PORTONE_STORE_ID'])",
    "VITE_PORTONE_CHANNEL_KEY=$($external['VITE_PORTONE_CHANNEL_KEY'])",
    "PORTONE_API_SECRET=$($external['PORTONE_API_SECRET'])",
    "MAFRA_OPEN_DATA_API_KEY=$($external['MAFRA_OPEN_DATA_API_KEY'])",
    "DEMO_ADMIN_PASSWORD=$adminPassword",
    "CAMERA_SOURCE_URL=$cameraSource",
    'CAMERA_FACILITY_ID=1',
    "CAMERA_ID=$cameraId"
)
[IO.File]::WriteAllLines((Join-Path $PSScriptRoot '.env.demo'), $lines, [Text.UTF8Encoding]::new($false))
Write-Host '시연용 .env.demo 파일을 생성했습니다.'
