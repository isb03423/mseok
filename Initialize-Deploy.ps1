$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

if (Test-Path -LiteralPath '.env') {
    Write-Host '기존 .env 파일을 사용합니다.'
    exit 0
}

function New-DeploySecret {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
        return [Convert]::ToBase64String($bytes)
    } finally {
        $generator.Dispose()
    }
}

$lines = Get-Content -LiteralPath '.env.example' -Encoding UTF8
foreach ($key in @('DB_PASSWORD', 'JWT_SECRET', 'FIELD_SERVICE_KEY', 'GPS_API_KEY')) {
    $lines = $lines -replace "^$key=$", "$key=$(New-DeploySecret)"
}

[IO.File]::WriteAllLines((Join-Path $PSScriptRoot '.env'), $lines, [Text.UTF8Encoding]::new($false))
Write-Host '배포 .env 파일을 생성했습니다. 외부 서비스 설정은 필요에 따라 채워 주세요.'
