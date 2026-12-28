param(
    [string]$GpsLog = (Join-Path $env:USERPROFILE 'Downloads/gps_log.csv')
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$compose = @('compose', '--env-file', '.env.demo', '-p', 'bionex-demo', '-f', 'compose.yaml', '-f', 'compose.demo.yaml')

$settings = @{}
foreach ($line in Get-Content -LiteralPath '.env.demo') {
    if ($line -match '^([^#=]+)=(.*)$') { $settings[$Matches[1]] = $Matches[2] }
}
$backend = Join-Path $settings['BIONEX_SOURCE_ROOT'] 'backend'
$dataDir = Join-Path $PSScriptRoot '.demo-data'

function Update-DailyDemoRoutes {
    # 당일 선별 범위에 각 차량의 출발점이 있는지 검사한다.
    $needsDaily = & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -Atc `
        "SELECT EXISTS (SELECT 1 FROM driver_travel_plan p JOIN vehicle_entry e ON e.entry_id=p.departure_entry_id JOIN plate_recognition r USING(recognition_id) WHERE r.event_key ~ '^demo-trip-6(00[1-9]|0[1-9][0-9]|1[0-2][0-9])-departure$' AND p.started_at::date <> current_date)"
    if ($LASTEXITCODE -ne 0) { throw '당일 시연 경로 확인에 실패했습니다.' }
    if ($needsDaily -eq 'f') { return }

    # 자정을 갓 지난 경우에는 도로 주행 시간만큼 당일 기록을 확보할 수 없다.
    $enoughTime = & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -Atc `
        "SELECT now() - current_date::timestamptz >= interval '38 minutes'"
    if ($LASTEXITCODE -ne 0) { throw '시연 날짜 확인에 실패했습니다.' }
    if ($enoughTime -eq 'f') {
        Write-Host '현재는 자정 직후입니다. 경로 전체는 전날을 포함해 조회할 수 있습니다.'
        return
    }

    $query = @'
COPY (SELECT facility_id, facility_type, coalesce(facility_subtype,'') AS facility_subtype, facility_name,
             region, latitude, longitude, mafra_key,
             (SELECT min(user_id) FROM user_account u WHERE u.facility_id=f.facility_id AND u.role='HUB_ADMIN') AS hub_admin_id
      FROM facility f WHERE latitude IS NOT NULL AND longitude IS NOT NULL AND catalog_visible
      ORDER BY facility_id) TO STDOUT WITH CSV HEADER
'@
    $rows = & docker @compose exec -T -e PGCLIENTENCODING=UTF8 db psql -X -qAt -U mseok_demo -d mseok_demo -c $query
    if ($LASTEXITCODE -ne 0) { throw '당일 경로용 시설 데이터를 읽지 못했습니다.' }
    $catalog = Join-Path $dataDir 'linked-facilities.csv'
    [IO.File]::WriteAllLines($catalog, [string[]]$rows, [Text.UTF8Encoding]::new($false))
    & python -X utf8 (Join-Path $backend 'scripts/generate-demo-routes.py') --output $dataDir --daily-facilities $catalog
    if ($LASTEXITCODE -ne 0) { throw '당일 도로 경로 생성에 실패했습니다.' }

    foreach ($filename in @('daily-route-sites.csv','daily-route-points.csv')) {
        & docker @compose cp (Join-Path $dataDir $filename) "db:/tmp/$filename"
        if ($LASTEXITCODE -ne 0) { throw '당일 경로 CSV 복사에 실패했습니다.' }
    }
    & docker @compose cp (Join-Path $backend 'scripts/refresh-demo-daily-routes.sql') db:/tmp/refresh-demo-daily-routes.sql
    if ($LASTEXITCODE -ne 0) { throw '당일 경로 SQL 복사에 실패했습니다.' }
    & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -f /tmp/refresh-demo-daily-routes.sql
    if ($LASTEXITCODE -ne 0) { throw '당일 경로 갱신에 실패했습니다.' }
    & docker @compose exec -T db rm /tmp/daily-route-sites.csv /tmp/daily-route-points.csv /tmp/refresh-demo-daily-routes.sql
}

function Normalize-DemoWorkflow {
    & docker @compose cp (Join-Path $backend 'scripts/normalize-demo-workflow.sql') db:/tmp/normalize-demo-workflow.sql
    if ($LASTEXITCODE -ne 0) { throw '시연 업무 데이터 보정 SQL 복사 실패' }
    & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -f /tmp/normalize-demo-workflow.sql
    if ($LASTEXITCODE -ne 0) { throw '시연 업무 데이터 정합성 확인 실패' }
    & docker @compose exec -T db rm /tmp/normalize-demo-workflow.sql
}

# Spring이 마지막 Flyway 마이그레이션까지 적용한 뒤 시드 SQL을 실행한다.
for ($attempt = 0; $attempt -lt 60; $attempt++) {
    $ready = & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -Atc `
        "SELECT EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '28' AND success)" 2>$null
    if ($LASTEXITCODE -eq 0 -and $ready -eq 't') { break }
    Start-Sleep -Seconds 2
}
if ($ready -ne 't') { throw '시연 DB 마이그레이션 완료를 확인하지 못했습니다.' }

$seeded = & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -Atc `
    "SELECT EXISTS (SELECT 1 FROM user_account WHERE login_id = 'seed.control')"
if ($LASTEXITCODE -ne 0) { throw '시연 데이터 확인에 실패했습니다.' }
& docker @compose cp (Join-Path $backend 'scripts/seed-demo.sql') db:/tmp/seed-demo.sql
if ($LASTEXITCODE -ne 0) { throw '시드 SQL 복사에 실패했습니다.' }
if ($seeded -eq 't') {
    & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -f /tmp/seed-demo.sql
    if ($LASTEXITCODE -ne 0) { throw '기존 시연 데이터 확인에 실패했습니다.' }
    & docker @compose exec -T db rm /tmp/seed-demo.sql
} else {
    & python -X utf8 (Join-Path $backend 'scripts/generate-demo-routes.py') --gps-log $GpsLog --output $dataDir
    if ($LASTEXITCODE -ne 0) { throw '도로 및 GPS 데이터 생성에 실패했습니다.' }

    $seedHash = $settings['DEMO_ADMIN_PASSWORD'] | & docker @compose exec -T frontend caddy hash-password --algorithm bcrypt
    if ($LASTEXITCODE -ne 0 -or $seedHash -notmatch '^\$2[aby]\$') { throw '관리자 비밀번호 해시 생성에 실패했습니다.' }
    foreach ($filename in @('demo-sites.csv', 'demo-points.csv')) {
        & docker @compose cp (Join-Path $dataDir $filename) "db:/tmp/$filename"
        if ($LASTEXITCODE -ne 0) { throw '경로 CSV 복사에 실패했습니다.' }
    }
    & docker @compose exec -T -e "BIONEX_SEED_PASSWORD_HASH=$seedHash" db psql -X -U mseok_demo -d mseok_demo -f /tmp/seed-demo.sql
    if ($LASTEXITCODE -ne 0) { throw '시연 DB 적재에 실패했습니다.' }
    & docker @compose exec -T db rm /tmp/demo-sites.csv /tmp/demo-points.csv /tmp/seed-demo.sql
    if ($LASTEXITCODE -ne 0) { throw '컨테이너의 시딩 임시 파일을 제거하지 못했습니다.' }
}

$needsPublic = & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -Atc `
    "SELECT EXISTS (SELECT 1 FROM facility WHERE facility_type IN ('DISINFECTION_HUB','CHECKPOINT') AND mafra_key IS NULL AND address LIKE '% (시연용 시설)')"
if ($LASTEXITCODE -ne 0) { throw '공공시설 연결 여부를 확인하지 못했습니다.' }
if ($needsPublic -eq 'f') {
    Write-Host '실제 공공시설 및 시연 경로가 연결되어 있습니다.'
    Update-DailyDemoRoutes
    Normalize-DemoWorkflow
    return
}

# 기존 개발 DB에서 최초 수집한 공공시설만 추출하여 독립 시연 DB에서 재사용한다.
$catalog = Join-Path $dataDir 'mafra-facilities.csv'
if (-not (Test-Path -LiteralPath $catalog)) {
    $localDb = @{}
    foreach ($line in Get-Content -LiteralPath (Join-Path $backend '.env')) {
        if ($line -match '^(DB_URL|DB_USERNAME|DB_PASSWORD)=(.*)$') { $localDb[$Matches[1]] = $Matches[2] }
    }
    $jdbc = [uri]$localDb['DB_URL'].Substring(5)
    $hostname = if ($jdbc.Host -in @('localhost','127.0.0.1','::1')) { 'host.docker.internal' } else { $jdbc.Host }
    $port = if ($jdbc.Port -eq -1) { 5432 } else { $jdbc.Port }
    $query = @'
COPY (SELECT facility_type,facility_name,address,region,latitude,longitude,operating_hours,public_contact_phone,
             mafra_key,mafra_synced_at FROM facility WHERE mafra_key IS NOT NULL AND catalog_visible
      AND facility_type IN ('DISINFECTION_HUB','CHECKPOINT') ORDER BY facility_type,mafra_key) TO STDOUT WITH CSV HEADER
'@
    $rows = & docker @compose exec -T -e "PGPASSWORD=$($localDb['DB_PASSWORD'])" -e PGCONNECT_TIMEOUT=5 `
        -e PGCLIENTENCODING=UTF8 db psql -X -qAt -h $hostname -p $port -U $localDb['DB_USERNAME'] `
        -d $jdbc.AbsolutePath.TrimStart('/') -c $query
    if ($LASTEXITCODE -ne 0) { throw '로컬 DB의 공공시설 목록을 읽지 못했습니다.' }
    [IO.File]::WriteAllLines($catalog, [string[]]$rows, [Text.UTF8Encoding]::new($false))
}

& python -X utf8 (Join-Path $backend 'scripts/generate-demo-routes.py') --output $dataDir --public-facilities $catalog
if ($LASTEXITCODE -ne 0) { throw '공공시설 경유 도로 경로 생성에 실패했습니다.' }

foreach ($filename in @('mafra-facilities.csv', 'public-route-sites.csv', 'public-route-points.csv')) {
    & docker @compose cp (Join-Path $dataDir $filename) "db:/tmp/$filename"
    if ($LASTEXITCODE -ne 0) { throw '공공시설 경로 CSV 복사에 실패했습니다.' }
}
foreach ($filename in @('seed-demo-public-facilities.sql', 'link-demo-public-facilities.sql')) {
    & docker @compose cp (Join-Path $backend "scripts/$filename") "db:/tmp/$filename"
    if ($LASTEXITCODE -ne 0) { throw '공공시설 SQL 복사에 실패했습니다.' }
    & docker @compose exec -T db psql -X -U mseok_demo -d mseok_demo -f "/tmp/$filename"
    if ($LASTEXITCODE -ne 0) { throw '시연 데이터와 실제 공공시설 연결에 실패했습니다.' }
    & docker @compose exec -T db rm "/tmp/$filename"
}
& docker @compose exec -T db rm /tmp/mafra-facilities.csv /tmp/public-route-sites.csv /tmp/public-route-points.csv
Update-DailyDemoRoutes
Normalize-DemoWorkflow
