# 작업 규칙
- 공개 저장소다. 개인정보(이름, 주소지, 전역일, 이메일, 비밀번호)를 넣지 않는다.
- `feed/items.json`을 고친 뒤에는 `python3 tools/check_feed.py`가 "정상"이어야 올린다.
- 공고 `id`는 한 번 정하면 바꾸지 않는다. 앱이 id로 새 공고와 일정 변경을 구분한다.
- 날짜 비교 규칙은 `Feed.java`의 `sig()`와 `index.html`의 `sig()`가 같아야 한다.
- `app/`을 고치면 `build` 작업이 가상 휴대폰 시험 뒤 새 설치 파일을 만든다. 시험 결과는 `test-result` 브랜치에 있다.
- 화면(`index.html`)만 고치면 시험 뒤 `ui/latest.json`으로 배포되어 설치된 앱에 자동 반영된다. 휴대폰 기능(java, res, 매니페스트)을 고치면 새 설치 파일도 나온다. `ui/latest.json`은 손으로 고치지 않는다.
- `Bridge`에 기능을 더하고 화면이 그것을 꼭 필요로 하면 `Ui.API`와 `native-api` 값을 함께 올린다.
