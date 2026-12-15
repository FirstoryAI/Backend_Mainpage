# FIRSTORY 백엔드 API 문서 (프론트 담당자용)

화면에 백엔드 API를 붙일 때 보는 문서다.

| 문서 | 내용 |
|---|---|
| [README.md](README.md) | 지금 이 문서. 주소, 프론트 개발 서버 연결, 자주 나는 문제 |
| [auth.md](auth.md) | 쿠키, CSRF, 401 처리, 카카오 로그인, 민감 작업 |
| [screens.md](screens.md) | 화면별로 부를 API와 응답에서 볼 필드 |
| [errors.md](errors.md) | 오류 코드 전체 |
| [fake-ai.md](fake-ai.md) | 가짜 AI와 진짜 AI의 차이, 실패 흉내 표시 |
| [firstory.http](firstory.http) | 바로 실행해 보는 요청 모음 (IntelliJ / VS Code) |

## 1. 주소

개발 서버 주소는 팀에서 따로 공유한다(코드와 문서에는 적지 않는다). 백엔드를 내 컴퓨터에서 띄울 때는 저장소 루트 `CLAUDE.md`의 "로컬 실행"을 따른다(`local` 프로필, 포트 8081).

| 무엇 | 경로 |
|---|---|
| API | `/api/...` |
| Swagger UI | `/swagger-ui/index.html` (local, dev 프로필만) |
| 헬스체크 | `GET /api/health` |

Swagger에서 직접 눌러 볼 때는 먼저 `GET /api/auth/csrf`를 실행한다. 이후 POST/PUT/PATCH/DELETE에는 Swagger가 CSRF 헤더를 알아서 붙인다.

local과 dev 서버는 메일을 실제로 보내지 않으면 이메일 인증번호가 항상 **`000000`** 이다. local은 카카오도 가짜라 아무 `code`로 `POST /api/auth/kakao/login`을 부르면 `kakao-{code}@example.com` 회원이 된다.

## 2. 프론트 개발 서버 연결

### 권장: 개발 서버 프록시

운영도 프론트와 API가 같은 출처(`/api`)에 붙는다. 프록시를 쓰면 개발 중에도 같은 출처라서 **CORS와 쿠키 문제가 없다.** 프론트 코드는 `fetch('/api/...')`처럼 상대 경로로 부른다.

```js
// vite.config.js
export default {
  server: {
    proxy: {
      // 로컬 백엔드는 'http://localhost:8081'
      '/api': { target: '{개발 서버 주소}', changeOrigin: true },
    },
  },
}
```

`localhost`는 http여도 Secure 쿠키를 받는다.

### 프록시를 못 쓸 때: CORS

서버의 `ALLOWED_ORIGINS`(쉼표로 여러 개, local 기본 `http://localhost:5173`)에 프론트 출처가 있어야 한다. 이때 주의할 점:

- **모든 요청에 쿠키를 포함한다.** `fetch(url, { credentials: 'include' })`, axios는 `withCredentials: true`. 빠뜨리면 로그인이 안 된 것처럼 401이 난다.
- **CSRF 헤더를 직접 붙인다.** `XSRF-TOKEN` 쿠키 값을 읽어 `X-XSRF-TOKEN` 헤더로 보낸다([auth.md](auth.md)).
- `localhost`와 `127.0.0.1`을 섞어 쓰지 않는다. 다른 사이트로 취급되어 쿠키가 따로 놀고 403/401이 난다.
- 허용한 요청 헤더는 `Content-Type`, `X-XSRF-TOKEN`뿐이다. 다른 헤더를 붙이면 CORS preflight에서 막힌다.

## 3. 자주 나는 문제

| 증상 | 원인과 해결 |
|---|---|
| 상태를 바꾸는 요청이 403 `FORBIDDEN` | CSRF 헤더가 없다. 앱을 열 때와 로그아웃 뒤 `GET /api/auth/csrf`를 불렀는지 확인 |
| 모든 요청이 401 | 쿠키가 안 붙는다. 프록시를 쓰거나 `credentials: 'include'` |
| 서버를 다시 띄웠더니 만들던 동화의 인터뷰·생성이 `AI_STATE_MISMATCH` | 가짜 AI는 진행 상태를 메모리에만 둔다. 새 동화를 만든다 ([fake-ai.md](fake-ai.md)) |
| 오류 문장이 바뀌어 분기가 깨짐 | 오류 `message`는 다듬어질 수 있다. 분기는 항상 `code`로 한다 ([errors.md](errors.md)) |
