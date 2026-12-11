# AI 백엔드

## 로컬 실행

Python 3.12를 사용합니다. `ai-backend` 개발 브랜치의 루트 또는 `main` 브랜치의 `ai-backend/`에서 실행합니다.

```powershell
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m uvicorn main:app --reload
```

macOS와 Linux에서는 `python3.12 -m venv .venv`로 가상 환경을 만들고 `.venv/bin/python`을 사용합니다.

- [서버 상태 확인](http://127.0.0.1:8000/health)에서 `{"status":"ok"}`가 반환됩니다.
- [Swagger UI](http://127.0.0.1:8000/docs)에서 API를 확인할 수 있습니다.
