# BIONEX Docker HTTPS 배포

배포 주소는 https://bionex.kro.kr 입니다. Caddy가 Vue 정적 파일을 제공하고 Spring Boot의 API와 GPS 수집 요청을 전달합니다.
PostgreSQL과 Spring Boot 포트는 Docker 내부 네트워크에서만 접근합니다.
DB와 Caddy 인증서는 Docker 볼륨에 저장됩니다.
현재 배포에는 프론트엔드, Spring Boot, PostgreSQL이 포함됩니다. 카메라 중계, 번호판 인식 및 설비 AI 예측은 후속 연동 기능입니다.

## 다른 Windows 서버 PC에서 실행

1. Docker Desktop의 Linux 컨테이너 엔진을 실행합니다.
2. `bionex.kro.kr`의 DNS A 레코드가 서버의 공인 IP를 가리키는지 확인합니다.
   공유기를 사용한다면 TCP 80, 443 포트를 서버 PC로 포워딩하고 방화벽의 인바운드 연결도 허용합니다.
   HTTP/3을 사용하려면 UDP 443도 허용합니다.
3. 압축을 푼 프로젝트 루트에서 PowerShell로 다음을 실행합니다.

```powershell
powershell -ExecutionPolicy Bypass -File .\Initialize-Deploy.ps1
docker compose config --quiet
docker compose up -d --build --remove-orphans
docker compose ps
docker compose logs --tail=60 frontend
```

`Initialize-Deploy.ps1`은 처음 실행할 때만 DB 비밀번호, JWT 서명 키, 현장 서비스 키, GPS 키를 생성합니다.
기존 `.env`를 사용 중이면 그 파일을 읽습니다. DB를 재사용할 때 기존 DB 비밀번호와 JWT 서명 키를 유지하세요.
인증서 발급이 완료되면 HTTP 요청은 HTTPS로 자동 전환됩니다.
루트 `.env`의 `ACME_EMAIL`에 사용 중인 이메일 주소를 설정합니다.
`kro.kr` 공용 도메인의 Let's Encrypt 발급 한도(HTTP 429)를 피하기 위해 기본 인증서 발급기관(`ACME_CA`)은 ZeroSSL(`https://acme.zerossl.com/v2/DV90`)로 설정되어 있으며, 필요 시 `.env`의 `ACME_CA`로 변경할 수 있습니다.

## 외부 서비스 연결

첫 실행 전 루트 `.env`에 필요한 값을 입력합니다. 값 수정 후 `docker compose up -d --build --remove-orphans`로 갱신합니다.

- 카카오맵은 `VITE_KAKAO_MAP_APP_KEY`를 설정하고 카카오디벨로퍼스에 `https://bionex.kro.kr`을 등록합니다.
- PortOne은 `VITE_PORTONE_STORE_ID`, `VITE_PORTONE_CHANNEL_KEY`, `PORTONE_API_SECRET`을 같은 상점 기준으로 설정합니다.
- 방역시설 공공데이터는 `MAFRA_OPEN_DATA_API_KEY`와 배포 서버의 인증 IP 설정이 필요합니다.
- GPS 장비는 `https://bionex.kro.kr/internal/gps-tracks`로 요청하고 `X-GPS-API-Key` 헤더를 사용합니다.

공개 HTTPS URL은 브라우저의 로그인 쿠키와 API 요청에 사용됩니다.

## 데이터 초기화

DB는 최초 실행 때 Flyway에서 스키마를 생성합니다. 신규 운영 환경에는 승인된 업무 데이터와 관리자 계정을 구성해야 합니다.
시연 환경에서만 기존 합성 시드 SQL을 사용할 수 있습니다.

Spring 기동이 끝난 후 아래 명령을 PowerShell에서 실행합니다.

```powershell
$seedPassword = [Net.NetworkCredential]::new('', (Read-Host '시연 관리자 비밀번호' -AsSecureString)).Password
$seedHash = $seedPassword | docker compose exec -T frontend caddy hash-password --algorithm bcrypt --bcrypt-cost 12
if ($LASTEXITCODE -ne 0) { throw '비밀번호 해시 생성 실패' }
docker compose cp backend/scripts/seed-local.sql db:/tmp/seed-local.sql
docker compose exec -T -e "BIONEX_SEED_PASSWORD_HASH=$seedHash" db sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f /tmp/seed-local.sql'
Remove-Variable seedPassword, seedHash
```

시연 관리자 ID는 `seed.control`, 거점관리자 ID는 `seed.hub01`입니다.
실제 DB를 이전하는 경우 해당 환경의 백업·복원 절차를 따르고, Flyway V12 적용 전 백업을 확인합니다.

## 검증 및 상태 확인

```powershell
curl.exe -I http://bionex.kro.kr
curl.exe -I https://bionex.kro.kr
docker compose exec -T db pg_isready -d mseok
docker compose logs --tail=60 backend
```

HTTP는 HTTPS로 리다이렉트되고 HTTPS 로그인 화면은 200을 반환해야 합니다.

## 임시 HTTPS 테스트

`compose.test.yaml`은 다른 배포 프로젝트와 포트를 공유하지 않는 테스트 설정입니다.
테스트용 `.env.test`를 별도로 준비하고 신규 프로젝트 이름을 사용합니다.
독립 개발 폴더들이 통합 저장소의 상위 경로에 있는 현재 개발 환경에서는 `BIONEX_SOURCE_ROOT=..`로 지정하면 최신 개발 소스를 빌드합니다. 배포 패키지와 통합 브랜치를 빌드하는 경우 기본값 `.`을 사용합니다.
먼저 터널을 실행하여 로그에 표시되는 도메인을 `.env.test`의 `APP_DOMAIN`에 지정한 후 서비스를 시작합니다.

```powershell
docker compose --env-file .env.test -p bionex-test -f compose.yaml -f compose.test.yaml up -d tunnel
docker compose --env-file .env.test -p bionex-test -f compose.yaml -f compose.test.yaml logs tunnel
docker compose --env-file .env.test -p bionex-test -f compose.yaml -f compose.test.yaml up -d --build --remove-orphans
```

Cloudflare 임시 터널의 주소는 터널을 재시작하면 변경될 수 있으며 SSE는 지원하지 않습니다.
현재 PC에서는 https://localhost:8443 으로 직접 접속하면 SSE도 확인할 수 있습니다.
로컬 HTTPS의 인증서는 Caddy 내부 CA에서 발급되므로 해당 CA를 신뢰하도록 설정하기 전에는 브라우저 인증서 경고가 표시됩니다.
로컬 CA의 공개 인증서는 다음 명령으로 추출할 수 있습니다.

    docker compose --env-file .env.test -p bionex-test -f compose.yaml -f compose.test.yaml cp frontend:/data/caddy/pki/authorities/local/root.crt bionex-local-ca.crt

실제 운영 환경에서는 기본 Compose의 Caddy HTTPS를 사용합니다.
테스트 종료 후 테스트 프로젝트만 중지할 수 있습니다.

```powershell
docker compose --env-file .env.test -p bionex-test -f compose.yaml -f compose.test.yaml down
```

## 참고 자료

- [Caddy 자동 HTTPS](https://caddyserver.com/docs/automatic-https)
- [Caddy reverse_proxy](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy)
- [Docker Compose 빌드 구성](https://docs.docker.com/reference/compose-file/build/)
- [Cloudflare Quick Tunnel](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/)
