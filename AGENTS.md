# 현장 장비 개발 지침

- Raspberry Pi 4와 Raspberry Pi OS의 시스템 Python을 기준으로 한다. 설치·실행·검증은 `README.md`를 따른다.
- FastAPI 서버 하나에서 카메라 `/video` MJPEG와 초음파 `/distance` 조회를 제공한다.
- 장비별 기능과 호스트 의존성을 구분하고, 종료 및 예외 발생 시 카메라와 GPIO 리소스를 해제한다.
- 팀 공통 코딩 규칙 COM-01~12를 적용한다. 통합 저장소에서는 `backend/.ai/rules/common.md`와 `backend/.ai/rules/skills.md`를 확인한다.
- 운영 주소, 식별 가능한 차량 영상, 인증 정보는 코드와 검증 자료에 포함하지 않는다.
- 변경 범위, 실행한 검증 결과, 실제 장비에서 확인하지 못한 사항을 완료 보고에 남긴다.
