# AI 백엔드

## 로컬 실행

Python 3.12.0과 uv를 사용합니다. `ai-backend` 개발 브랜치의 루트 또는 `main` 브랜치의 `ai-backend/`에서 실행합니다.

```sh
uv sync --locked
uv run --locked uvicorn app.main:app --reload
```

- [서버 상태 확인](http://127.0.0.1:8000/health)에서 `{"status":"ok"}`가 반환됩니다.
- [Swagger UI](http://127.0.0.1:8000/docs)에서 API를 확인할 수 있습니다.

## 코드 검증

```sh
uv run --locked pyright
uv run --locked ruff format --check .
uv run --locked ruff check .
uv run --locked python -m pytest
```
