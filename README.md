# 명석한지성

`main`은 통합 브랜치입니다. 개발 브랜치에서는 각 프로젝트의 파일을 저장소 루트에서 관리합니다.

| 개발 브랜치 | `main` 경로 | 프로젝트 |
| --- | --- | --- |
| `ai-backend` | [`ai-backend/`](ai-backend/) | FastAPI AI 백엔드 |
| `backend` | [`backend/`](backend/) | Spring Boot 백엔드 |
| `frontend` | [`frontend/`](frontend/) | Vue 프론트엔드 |

## 개발 브랜치에서 main으로 통합

담당 개발 브랜치에서 변경을 커밋하고 GitHub에 push합니다. 그다음 통합 저장소의 `main`에서 아래 명령을 실행합니다. 예시는 `backend` 기준이며, 다른 영역을 통합할 때는 경로와 브랜치 이름을 함께 바꿉니다.

```sh
git switch main
git pull --ff-only origin main
git subtree pull --prefix=backend origin backend -m "YYYY-MM-DD 이름: 백엔드 변경 통합"
git push origin main
```

## Docker HTTPS 배포

프로젝트 루트에서 프론트엔드, Spring Boot, PostgreSQL을 Docker Compose로 실행합니다.

```powershell
powershell -ExecutionPolicy Bypass -File .\Initialize-Deploy.ps1
docker compose up -d --build --remove-orphans
```

운영 접속 주소는 https://bionex.kro.kr 입니다. 환경변수와 로컬 HTTPS 테스트 방법은 [Docker HTTPS 배포 안내](README-DEPLOY.md)를 참고합니다.
