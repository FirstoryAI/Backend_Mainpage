# 화면별 API 순서

와이어프레임 화면 번호 기준이다. 요청·응답의 전체 필드는 Swagger(http://localhost:8081/swagger-ui/index.html)에 있고, 여기에는 **언제 무엇을 부르고 응답에서 무엇을 보면 되는지**만 적는다.

- 경로의 `{id}`는 동화 id(`storyId`), `{sessionId}`는 읽기 세션 id다.
- 상태를 바꾸는 요청에는 `X-XSRF-TOKEN` 헤더가 필요하다 ([auth.md](auth.md)).
- 오류 응답은 항상 `{"code": "...", "message": "..."}`. `message`는 사용자에게 그대로 보여 줘도 되는 문장이다 ([errors.md](errors.md)).
- 시각은 모두 UTC ISO-8601(`2026-10-23T02:15:00Z`). 화면에는 한국 시간으로 바꿔 보여 준다.
- AUTH 화면 번호가 와이어프레임과 다르면 화면 이름을 기준으로 본다.

## 동화 상태 (`status`)

| status | 뜻 | 보통 가는 화면 |
|---|---|---|
| `DRAFT` | 입력 중 (CRT-01~04) | CRT-01~04 (`GET /draft`로 이어서) |
| `INTERVIEWING` | 인터뷰 중 | CRT-05 |
| `CONFIRMING` | 인터뷰 끝, 만들기 전 확인 | CRT-06 |
| `REQUESTED`, `GENERATING_TEXT`, `GENERATING_IMAGES` | 만드는 중 | GEN-01 |
| `REVIEWING` | 다 만들어져 부모 확인 대기 | REV-01 |
| `COMPLETED` | 확정됨 | LIB-02, GDE-01, RD-01 |
| `FAILED` | 만들지 못함 | ST-03 |
| `BLOCKED` | 위기 신호로 차단 | ST-05 |

서재 카드와 상세의 `label`("만들던 이야기", "확인을 기다려요", "아직 안 읽었어요" 등)은 서버가 정한 문구라 그대로 보여 준다.

---

## LND-01 랜딩

부르는 API 없음. (앱 공통으로 처음 열 때 `GET /api/auth/csrf`, 로그인 여부는 `GET /api/me` 200/401로 판단해 HOME-01로 바로 보낼 수 있다.)

## AUTH-01 로그인

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/auth/csrf` (앱 시작 시 한 번 했으면 생략) | 204 |
| 로그인 버튼 | `POST /api/auth/login` `{email, password, rememberMe}` | 200 `{id, email, onboardingSeen, emailNotify, kakaoLinked, hasPassword}` |
| 카카오로 시작하기 | 카카오 인가 → `POST /api/auth/kakao/login` `{code, redirectUri, rememberMe}` | `LOGGED_IN`이면 위와 같은 `me`, `SIGNUP_REQUIRED`면 AUTH-04 |
| 다음 화면 | `onboardingSeen`이 false면 ONB-01, 아니면 HOME-01 | |

오류: 401 `INVALID_CREDENTIALS`(입력란 아래 메시지), 423 `ACCOUNT_LOCKED`. 카카오: 409 `KAKAO_EMAIL_REGISTERED`(같은 이메일의 이메일 회원. 이메일 로그인으로 안내), 400 `KAKAO_LOGIN_FAILED`(카카오 로그인부터 다시), 503 `KAKAO_UNAVAILABLE`. 자세한 흐름은 auth.md "카카오 로그인".

## AUTH-02 가입 정보·약관 동의

| 때 | API | 볼 것 |
|---|---|---|
| 이메일 입력 (다음으로 넘어가기 전) | `POST /api/auth/email/check` `{email}` | 200 `{available}`. false면 "이미 가입된 이메일이에요" 안내 |
| 약관 항목 | (API 없음) `consents` 키: `GUARDIAN`, `TERMS`, `PRIVACY`(필수), `EMAIL_NOTIFY`(선택, 동화 제작 소식을 이메일로 받기) | |
| 가입 버튼 (AUTH-03 인증을 마친 뒤) | `POST /api/auth/signup` `{email, password, consents: {GUARDIAN: true, ...}, termsVersion: "2026-10-01"}` | 201 MeResponse. **바로 로그인된 상태** |
| 다음 화면 | ONB-01 | |

- `email/check`는 같은 IP에서 1분에 10번까지(429 `EMAIL_CHECK_RATE_LIMITED`). 글자를 칠 때마다 부르지 말고 입력을 마쳤을 때(다음 버튼, 입력란을 벗어날 때) 한 번 부른다. 형식이 틀리면 400 `VALIDATION_FAILED`.

오류: 409 `DUPLICATE_EMAIL`(미리 확인했어도 그사이 누가 가입했을 수 있다), 400 `INVALID_PASSWORD_FORMAT`, `REQUIRED_CONSENT_MISSING`, `EMAIL_NOT_VERIFIED`(인증 안 했거나 10분 지남, 인증한 이메일과 다름).

## AUTH-03 이메일 인증

| 때 | API | 볼 것 |
|---|---|---|
| 인증번호 받기 | `POST /api/auth/email/send-code` `{email: "parent@example.com", purpose: "SIGNUP"}` | 200 `{expiresInSeconds: 300}` → 5분 타이머, "메일함을 확인해 주세요" |
| 확인 | `POST /api/auth/email/verify` `{email, code}` | 204 → 인증 완료 표시 |

- local, dev(메일을 보내지 않는 서버) 인증번호는 `000000`. 실제로 메일을 보내는 서버는 무작위 6자리.
- 다시 받기는 60초 뒤부터(429 `VERIFICATION_RESEND_TOO_SOON`), 1시간에 5번(429 `VERIFICATION_RATE_LIMITED`). 메일 서버 장애면 503 `EMAIL_SEND_FAILED`.
- 틀리면 400 `VERIFICATION_CODE_MISMATCH`, 5번 틀리면 429 `VERIFICATION_ATTEMPTS_EXCEEDED`(다시 받기), 만료면 400 `VERIFICATION_EXPIRED`.
- 이미 가입된 이메일이면 send-code에서 409 `DUPLICATE_EMAIL`.
- 스팸함에 들어갈 수 있으니 "메일이 안 오면 스팸함도 확인해 주세요" 안내를 둔다.

## AUTH-04 카카오 가입 (화면 ID 미정)

카카오 로그인(AUTH-01)에서 `SIGNUP_REQUIRED`를 받았을 때. 같은 브라우저에서 10분 안에 끝낸다.

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | (API 없음) 카카오 로그인 응답의 `email`, `emailVerified` | `emailVerified`가 true면 이메일을 보여 주기만 한다 |
| 이메일 인증 (`emailVerified`가 false거나 `email`이 null일 때만) | AUTH-03과 같다 (`purpose: "SIGNUP"`) | 카카오 이메일을 미리 채워 둬도 된다 |
| 약관 항목 | AUTH-02와 같은 `consents` | |
| 가입 버튼 | `POST /api/auth/kakao/signup` `{email(인증한 경우만), consents, termsVersion}` | 201 MeResponse. **바로 로그인된 상태** → ONB-01 |

오류: 400 `KAKAO_SIGNUP_EXPIRED`(10분 지남, 다른 브라우저 → 카카오 로그인부터 다시), `EMAIL_NOT_VERIFIED`, `REQUIRED_CONSENT_MISSING`, 409 `KAKAO_EMAIL_REGISTERED`, `KAKAO_ACCOUNT_REGISTERED`.

## 비밀번호 찾기 (화면 ID 미정)

| 때 | API | 볼 것 |
|---|---|---|
| 인증번호 받기 | `POST /api/auth/email/send-code` `{email, purpose: "PASSWORD_RESET"}` | 200 → 인증번호 입력. 404 `EMAIL_NOT_REGISTERED` → "가입되지 않은 이메일이에요" |
| 확인 | `POST /api/auth/email/verify` `{email, code}` | 204 → 새 비밀번호 입력 |
| 새 비밀번호 | `POST /api/auth/password/reset` `{email, newPassword}` | 204 → 로그인 화면 (모든 기기 로그아웃됨) |

- 가입되지 않은 이메일(탈퇴한 회원 포함)은 404 `EMAIL_NOT_REGISTERED`이고 메일이 가지 않는다. 자세한 규칙은 auth.md "비밀번호 찾기".
- 비밀번호가 없는 카카오 회원도 여기서 비밀번호를 만든다.

## ONB-01 첫 방문 안내

| 때 | API |
|---|---|
| 닫기/시작하기 | `POST /api/me/onboarding-seen` → 204 |
| 다음 화면 | HOME-01 |

## HOME-01 홈

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/home` | `inProgress`(만드는 중·확인 대기·실패 최근 3개, 임시저장도 들어감), `recent`(최근 완성 3개), `counts{creating, reviewing, unread, read, failed, byCategory}`(서재 탭 숫자, 임시저장은 세지 않음. `byCategory`는 아래 LIB-01 주제 칩 숫자), `onboardingSeen`, `credits{beta, unlimited, remaining, total}`(아래 "베타 홈") |
| 이어 만들기 목록 | `GET /api/stories?filter=DRAFT&size=50` | 만들다 멈춘 임시저장 동화(`DRAFT`, `INTERVIEWING`, `CONFIRMING`)만, 최근 수정 순 |
| 카드 누름 | 카드 `status`로 화면을 고른다(위 표). 완성된 동화는 LIB-02 | |
| 새 동화 만들기 | CRT-01로 | |

**베타 홈 (동화 만들기 횟수)**: `credits.beta`가 `true`면 횟수가 보이는 베타 홈, `false`면 원래 홈. 베타 기간은 서버가 정한다(`BETA_INVITE_ONLY`). 날짜는 프론트에서 따지지 않는다.

```json
"credits": { "beta": true, "unlimited": false, "remaining": 1, "total": 2 }
```

- 버튼 `동화 만들기 ({remaining}/{total})`, 말풍선 `무료로 동화를 만들어볼 수 있는 횟수가 {remaining}회 남았어요`.
- `unlimited: true`(개발용 계정)는 `remaining`, `total`이 `null`이다. 숫자 없이 보여 준다.
- `total`은 지금 쓰는 무료 이용권의 전체 횟수(초대·사전 연락 2, 일반 1). 쓸 수 있는 이용권이 없으면(기한 지남) `0`.
- 숫자는 프론트에서 빼지 않는다. 새 동화의 생성을 시작할 때(`POST /confirm`) 서버가 1 줄인다. 홈에 들어올 때마다 다시 불러 서버 값을 쓴다.
- `unlimited`가 `false`이고 `remaining`이 0이면 새 동화 만들기 전에 안내한다. 서버도 `POST /api/stories`를 403 `STORY_LIMIT_REACHED`로 막는다.

**무료를 다 썼을 때 (정식 출시 알림)**: 남은 횟수가 0이면 "무료로 만들 수 있는 동화를 모두 만들었어요" 팝업 → [확인] → 플랜 팝업(화면에 고정 문구) → [정식 출시 알림 받기]에서 `POST /api/me/subscription-alert`(본문 없음) → 204. 여러 번 불러도 처음 신청 시각을 유지한다. 이미 신청했는지는 `GET /api/me`의 `subscriptionAlert`(true면 "알림 신청 완료"로 보여 줄 수 있다). 정식 출시되면 가입 이메일로 알린다(버튼 근처에 "정식 출시되면 이메일로 알려 드려요"를 함께 적는다).

카드(`StoryCardResponse`): `id, title, status, label, category, categoryLabel, coverUrl, childDisplayName, createdAt, updatedAt`. `category`는 상황 분류 코드(`SituationCategory`, 서재 주제 칩은 이 코드로 나눈다), `categoryLabel`은 상황 분류 문구("기타"를 골랐으면 직접 입력한 분류)이고, 상황을 아직 입력하지 않았으면 둘 다 null. `title`, `coverUrl`은 그림이 나오기 전엔 null. `coverUrl`은 **제목이 그림 안에 들어간 정사각형(1:1) 표지**다. 표지가 없는 예전 동화는 캐릭터 시트(16:9) 주소라, 칸은 `object-fit: cover`로 채운다. **차단된 동화(BLOCKED)는 홈과 서재에 나오지 않는다.**

---

## 동화 만들기 (CRT-01 ~ CRT-06)

### 위기 신호 분기 (모든 만들기 응답 공통)

글을 받는 API(상황, 아이, 전하고 싶은 말, 나누고 싶은 것, 인터뷰 답변, 다시 만들기 메모)의 응답에는 `safety`가 있다.

```json
{ "storyId": 12, "status": "DRAFT", "saved": true, "toneRequired": false,
  "safety": { "action": "PROCEED", "level": "OK", "category": null, "reason": null, "helpKind": null } }
```

| `safety.action` | 저장됨? | 프론트 처리 |
|---|---|---|
| `PROCEED` | 예 | 다음 단계로 |
| `CHOOSE_TONE` | 예 | **ST-04 분위기 선택**을 띄운다. 고르면 `PUT /tone` 후 원래 다음 단계로. `toneRequired`가 true가 된다 |
| `ASK_REVISE` | **아니오** | `safety.reason`을 안내로 보여 주고 **같은 화면에서 다시 쓰게** 한다. 인터뷰면 같은 질문이 다시 온다 |
| `BLOCK` | **아니오** | **ST-05 차단 화면**. `status`가 `BLOCKED`. `safety.helpKind`에 맞는 상담 기관을 프론트가 보여 준다 |

- `helpKind`: `CHILD_SAFETY`(아이 안전이 걱정됨) / `PARENTING`(양육 상담). **상담 기관 이름과 번호는 백엔드에 없다.** 프론트가 helpKind별로 정해서 보여 준다(문구 PM 확정 전).
- 차단된 동화에 다시 요청하면 409 `STORY_BLOCKED`. 나가기(`DELETE /api/stories/{id}`)와 조회만 된다.
- `ASK_REVISE`가 쌓이면(같은 동화에서 2번째) `BLOCK`이 된다.
- 다른 주제를 골라도 글 내용이 이별·죽음이면(막아 둔 주제) `ASK_REVISE`와 고정 문구가 온다. 이건 쌓이지 않아 `BLOCK`이 되지 않는다. 완성된 본문이 이별·죽음 이야기면 생성이 `OUTPUT_UNSAFE`로 실패한다(첫 생성이면 이용권을 돌려준다). 다시 시도할 수 있지만 같은 입력이라 또 실패하기 쉬워 새로 만드는 쪽이 낫다.
- 로컬에서 흉내 내려면 글에 `[[SENSITIVE]]`, `[[REVISE]]`, `[[CRISIS]]`를 넣는다 ([fake-ai.md](fake-ai.md)).

### CRT-01 · CRT-02 상황

| 때 | API | 볼 것 |
|---|---|---|
| "새 동화 만들기" | `POST /api/stories` | 201 `{storyId, status: "DRAFT"}` → 이후 모든 경로에 storyId |
| 다음 버튼 | `PUT /api/stories/{id}/situation` | `saved`, `safety.action` |

```json
{ "timing": "PAST", "category": "NEW_ENVIRONMENT", "customCategory": null,
  "description": "새 어린이집에 갔어요", "reactions": ["AVOIDED"], "customReaction": null, "emotions": ["SCARED"] }
```

- `timing`: `PAST`(있었던 일) / `UPCOMING`(앞으로 겪을 일). **UPCOMING이면 `reactions`, `emotions`를 보내지 않는다**(400 `MOMENT_ONLY_FOR_PAST`).
- `category`: `FRIEND_CONFLICT`, `NEW_ENVIRONMENT`, `SEPARATION`, `SAFETY`, `RULES`, `FAMILY_CHANGE`, `FEAR`, `OTHER`
  - **`SEPARATION`(이별 · 죽음)은 지금 막아 두었다**(서버 설정 `BLOCKED_TOPICS`, #79). 보내면 400 `CATEGORY_UNAVAILABLE`. 이미 이 칸으로 저장된 만들던 동화도 인터뷰 시작·만들기에서 같은 오류다.
- `reactions`: `CRIED`, `SILENT`, `ANGRY_OUTBURST`, `CLINGY`, `AVOIDED`, `ASKED_QUESTIONS`, `OTHER`
- `emotions`: `SAD`, `ANGRY`, `SCARED`, `CONFUSED`, `ASHAMED`, `EXCITED`, `UNKNOWN`
- `OTHER`를 고르면 `customCategory`/`customReaction` 필수(30자). `description`은 300자.
- 상황·반응·감정의 화면 문구는 아직 선택지 API가 없다([status.md](status.md)). 위 코드에 맞춰 임시 문구를 쓴다.

### CRT-03 아이 정보

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/children` (저장된 아이 목록), `GET /api/children/options` (성향·성별·좋아하는 것 버튼 문구와 제한) | |
| 다음 버튼 | `PUT /api/stories/{id}/child` | `saved`, `safety.action` |

```json
{ "childId": 3, "saveForNextTime": true,
  "profile": { "birthYm": "2021-03", "gender": "FEMALE", "traits": ["SHY"], "customTrait": null,
               "interestCodes": ["DINOSAUR"], "customInterests": ["기차"] } }
```

- 저장된 아이를 불러왔으면 `childId`, 새로 입력이면 `null`. `profile`은 **항상 화면의 최종 입력값**을 보낸다.
- "다음에도 이 아이 정보로 만들기" 체크 = `saveForNextTime`. 체크하면 새 아이는 저장(호칭 "아이 A" 자동), 불러온 아이는 입력값으로 갱신.
- 좋아하는 것은 `interestCodes` + `customInterests` 합쳐 5개까지(400 `INTERESTS_LIMIT_EXCEEDED`).

### CRT-04 전하고 싶은 말

| 때 | API | 볼 것 |
|---|---|---|
| 다음 버튼 | `PUT /api/stories/{id}/message` `{message}` | `saved`, `safety.action` |
| "잘 모르겠어요" | `{message: null}` 또는 빈 문자열 | |

### ST-04 이야기 분위기 선택

`safety.action`이 `CHOOSE_TONE`일 때 띄운다.

| 때 | API |
|---|---|
| 고르기 | `PUT /api/stories/{id}/tone` `{tone: "WARM"}` (`PLAIN`, `WARM`, `UNDECIDED`(정하지 못함) 중 하나) → 200 (safety는 null) |

분위기를 고르지 않고 CRT-06에서 확인하면 400 `TONE_REQUIRED`. `GET /draft`의 `toneRequired`, `tone`으로 다시 확인할 수 있다.

### CRT-05 인터뷰

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `POST /api/stories/{id}/interview/start` | 답변과 같은 `InterviewResponse`. 보통 `type: "QUESTION"`, `status: "INTERVIEWING"`, `turn: 1`, `question`. **바로 `type: "CONFIRM"`일 수 있다**(아래) |
| 답변 | `POST /api/stories/{id}/interview/answer` `{answer: "..."}` (500자) | 아래 |
| 건너뛰기 | `POST /api/stories/{id}/interview/answer` `{skip: true}` | 인터뷰가 끝난다 |

답변 응답(`InterviewResponse`): `status, type, turn, question, choices, summary, safety, toneRequired`

- `type: "QUESTION"` → `question`을 다음 질문으로 보여 준다. `turn`이 질문 번호.
- `choices`(문자열 0~4개) → 질문 아래 답변 카드. 누르면 그 문장을 `{answer: "..."}`로 보낸다(직접 쓴 답과 똑같이 위기 신호를 검사한다). 빈 목록이면 카드 없이 입력만 보여 준다. 질문이 아닌 응답(CONFIRM, 차단)은 항상 빈 목록이다.
- 카드는 저장하지 않는다. `ASK_REVISE`로 같은 질문을 다시 줄 때와 `GET /draft`로 이어서 만들 때는 카드가 없다.
- `type: "CONFIRM"` → 인터뷰 끝. `status`가 `CONFIRMING`, `summary`("이번 이야기에서 나누고 싶은 것", 부모에게 보여 줄 해요체 문장) → CRT-06.
- **질문 수는 0~15개 사이에서 동화마다 다르다.** "3/5" 같은 고정 진행 표시를 하지 않는다.
- **질문이 0개일 수 있다.** AI가 앞서 받은 입력만으로 충분하다고 보면 인터뷰 시작 응답이 바로 `type: "CONFIRM"`, `status: "CONFIRMING"`, `summary`다. 이때는 채팅 화면을 열지 않고 CRT-06으로 간다. 가짜 AI(local, dev)는 항상 질문 1부터 시작하므로 진짜 AI를 붙였을 때만 나온다.
- 응답이 수 초 걸린다(가짜 AI도 2초). 로딩 표시와 **중복 클릭 방지** 필수. 두 번 보내면 409 `AI_BUSY`.
- `ASK_REVISE`면 `question`에 같은 질문이 다시 온다. `CHOOSE_TONE`이면 진행하면서 `toneRequired: true`(CRT-06 전에 ST-04).
- AI 오류(503 `AI_UNAVAILABLE`, 409 `AI_BUSY`)면 아무것도 저장되지 않았으니 같은 답변으로 다시 보내면 된다.

### CRT-06 만들기 전 확인

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 / 이어서 만들기 | `GET /api/stories/{id}/draft` | `situation`, `child`, `parent.message`, `interview.turns[]{turnNo, question, answer}`, `interview.summary`, `interview.situationSummary`, `tone`, `toneRequired` |
| 아이 수정하기 | `PUT /api/stories/{id}/child` (CRT-03과 같은 본문) | `{saved, status: "CONFIRMING", safety, toneRequired}` |
| 상황 수정하기 | `PUT /api/stories/{id}/situation` (CRT-01·02와 같은 본문) | 같음. 상황이 바뀌면 `GET /draft`의 `interview.situationSummary`가 null이 된다 |
| 전하고 싶은 말 수정하기 | `PUT /api/stories/{id}/message` | 같음. 인터뷰가 채운 다른 값(방향 등)은 그대로 |
| 나누고 싶은 것 수정하기 | `PUT /api/stories/{id}/summary` `{summary}` (1~300자) | 같음. `GET /draft`의 `interview.summary`가 바뀐다 |
| 동화 만들기 버튼 | `POST /api/stories/{id}/confirm` | 202 `{status: "REQUESTED", runNo, stage, ...}` → GEN-01 |

- '상황' 카드는 `interview.situationSummary`(AI가 인터뷰 끝에 정리한 상황, 해요체 1~2문장)를 보여 주고, null이면 `situation.description`(부모가 쓴 원문)을 보여 준다. 상황을 고치면 AI가 다시 정리하지 않고 null이 되어 고친 원문이 보인다. 수정 폼은 늘 `situation.*` 원문으로 채운다.
- 수정은 `CONFIRMING`에서 된다(아이·상황·전하고 싶은 말은 `DRAFT`에서도). 인터뷰를 다시 하지 않고, 고친 내용은 "동화 만들기"를 누를 때 AI에 함께 간다. **지우고 다시 만들어 답변을 재생하는 우회는 필요 없다.**
- 고친 글도 위기 신호를 검사한다. 응답의 `safety`는 위 "위기 신호 분기" 표대로 처리한다(`ASK_REVISE`면 저장되지 않으니 같은 카드에서 다시 쓰게, `CHOOSE_TONE`이면 만들기 전에 ST-04).

`GET /draft`는 모든 상태에서 되므로 "만들던 이야기" 카드에서 이어서 만들 때도 쓴다. `status`를 보고 CRT-01~06 중 어디로 갈지 정한다.

---

## GEN-01 만드는 중

| 때 | API | 볼 것 |
|---|---|---|
| 들어와서 **3초마다** | `GET /api/stories/{id}/generation` | `status`, `stage`(1~4), `stageLabel`, `startedAt`, `error` |

- `stage`: 1 이야기 짜기, 2 글 쓰기, 3 그림 그리기, 4 책으로 묶기. `stageLabel`을 그대로 보여 줘도 된다.
- 이 API는 DB만 읽어서 3초마다 불러도 된다. 진행은 서버가 뒤에서 AI에 묻는다.
- **화면을 떠나도 생성은 계속된다.** "다 되면 알려 드릴게요, 나가셔도 돼요" 안내. 나중에 홈·서재 카드(`REVIEWING`)로 돌아온다. 이메일 알림 동의(`emailNotify`)를 했으면 완성/실패 메일이 간다(local은 로그만).
- `status`가 `REVIEWING` → REV-01. `FAILED` → ST-03. 폴링을 멈춘다.
- 진짜 AI는 3~4분, 가짜 AI(local)는 약 2분 40초.

## ST-03 만들지 못했어요

| 때 | API | 볼 것 |
|---|---|---|
| 다시 시도 | `POST /api/stories/{id}/retry` | 202 → GEN-01 (폴링 다시) |
| 나가기 | `DELETE /api/stories/{id}` → 204 | |

다시 시도는 다시 만들기 횟수에 들어가지 않는다. 로컬에서는 전하고 싶은 말에 `[[FAIL]]`을 넣으면 첫 생성이 실패한다.

---

## REV-01 미리보기

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/stories/{id}/preview` | `version{id, versionNo, title}`, `characterSheetUrl`, `coverUrl`, `frontCoverUrl`, `backCoverUrl`, `pages[]{pageNo, text, imageStatus, imageUrl, textPosition, textBlocks, soundWord, audioStatus, audioUrl}`, `regenerateRemaining` |
| 다시 만들기 | REV-02 | |
| 동화 설명과 부모용 가이드 | GDE-01 (`GET .../guide`, REVIEWING에서도 된다) | 동화 설명은 `beforeReading.intent` |
| 버전 목록 | 아래 "버전 목록" | |
| 이대로 확정 | REV-04 | |

**그림**

- `imageUrl`(예: `/api/stories/12/versions/30/pages/1/image`)을 **`<img src>`에 그대로** 넣는다. 쿠키가 자동으로 붙어 내 동화 그림만 보인다. 주소에 파일 경로는 없다.
- `audioUrl`(예: `/api/stories/12/versions/30/pages/1/audio`)은 그 쪽을 읽어 주는 음성(해설과 등장인물 목소리를 이은 mp3, `audio/mpeg`)이다. `<audio src>`에 그대로 넣는다(그림처럼 쿠키가 붙는다). `audioStatus`는 `"DONE"` | `"FAILED"` | `null`이고 **`DONE`일 때만 `audioUrl`이 있다**. `null`(옛 동화, 음성이 없는 쪽)이나 `FAILED`면 재생 버튼을 숨기고 글만 보여 주면 된다. 음성 재생은 **선택 기능**이라 붙이지 않아도 화면은 그대로 동작한다. 없는 음성 주소를 열면 404 `AUDIO_NOT_FOUND`.
- 음성은 HTTP Range 요청을 지원한다(`Range: bytes=0-1` → 206 + `Content-Range`, Range 없으면 200 전체, 응답에 `Accept-Ranges: bytes`). 아이폰·아이패드 Safari가 `<audio>`를 Range로 요청하므로 따로 할 일은 없고 `<audio src>`만 쓰면 된다.
- `imageStatus: "FAILED"`면 `imageUrl`이 null이다. **빈 자리(대체 그림)** 를 보여 주고 "그림만 다시"로 그 쪽을 다시 그리게 안내한다.
- `coverUrl`은 표지(제목이 들어간 정사각형 그림). 표지가 없는 버전이면 캐릭터 시트 주소다. `characterSheetUrl`은 주인공 기준 그림. 둘 다 null일 수 있다.
- `frontCoverUrl`, `backCoverUrl`은 책 맨 앞·맨 뒤에 넣는 앞표지(제목 포함)·뒤표지(빈 바탕에 주인공 혼자 작게, 글자 없음)다. 앞표지는 정사각형 표지(`coverUrl`)와 같은 그림이고 뒤표지는 1024×1024 정사각형이다(AI_worker#125 전 버전은 둘 다 1920×1088 가로). 없으면(이 기능 전에 만든 버전, 표지 실패) null이고, 그러면 지금처럼 1쪽부터 보여 준다.
- `textPosition`(`TOP` | `BOTTOM`)은 `textBlocks`가 `null`일 때(옛 동화, 그림이 실패한 쪽)만 쓰는 대체 글 자리다. 옛 그림은 그쪽 약 25%(11/4 전에 그린 그림은 30%)를 빈 바닥·벽·하늘로 비워 두었으므로 글 상자를 그 안에 가로로 넓게 놓으면 인물을 가리지 않는다. 빈 자리 경계가 딱 잘리지 않아 반투명 배경을 깔면 안전하다. 새 동화는 그림이 이쪽을 비우지 않고 `textBlocks`가 글 자리를 정한다. 예전에 만든 동화는 모두 `BOTTOM`이다.
- `textBlocks`는 쪽 글을 그림 위 어디에 얹을지 AI가 정한 덩어리 1~2개다: `[{paragraphs, x, y, color}]` (`paragraphs`는 문단 > 줄, `x`·`y`는 덩어리 왼쪽 위 모서리의 그림 폭·높이 대비 %, `color`는 `DARK` | `LIGHT`). 옛 동화와 그림이 실패한 쪽은 `null`이다. 미리보기와 함께 읽기(`/book`, 가이드 화면도 이걸 쓴다)가 같은 방식으로 그린다.
  - 가이드 질문이 있는 쪽(`prompts[].afterPage`)은 마지막 덩어리의 마지막 문단이 그 질문이다(`prompts[].question`과 같은 글). 본문과 같은 모양으로 그리면 된다. `text`에는 질문이 없어서, `textBlocks`가 `null`이거나 `text`로 그리는 화면(휴대폰 방식)에서는 질문이 쪽 글에 안 보인다. 이 변경이 배포된 뒤 새로 만든 동화(와 그 뒤 다시 만든 버전)부터다 (FirstoryAI/AI_worker#100)
  - `textBlocks`가 있으면 덩어리마다 그림 칸 안에 `position: absolute; left: x%; top: y%`로 놓는다. 배경 상자 없이 왼쪽 정렬이다. 그림 칸 비율이 그림(약 1.765)과 같아야 % 좌표가 맞는다.
  - 글자색은 `DARK` = 진한 회색(`#4a4a4a`), `LIGHT` = 흰색이다.
  - **글자 크기는 그림 칸 폭의 1.5%** (그림 칸에 `container-type: inline-size` → `1.5cqw`), 줄 높이 1.55, 문단 사이 0.6줄이다. AI가 이 크기로 자리를 잡았으므로 화면마다 px로 따로 정하면 덩어리가 넘친다.
  - 줄은 받은 대로 그린다(`white-space: nowrap`). 직접 줄바꿈하지 않는다. `**강조**`는 굵게 그린다(바로 아래 설명).
  - `textBlocks`가 `null`이면 지금처럼 `textPosition` 자리에 그린다. 휴대폰(760px 이하)도 지금 방식 그대로를 권한다(새 그림은 위·아래 띠를 비우지 않아 상자가 인물을 가릴 수 있다. 어떻게 할지는 프론트가 정한다).
- **글 덩어리 자리 옮기기 (#102)**: 의성어 조각 옮기기(#100)와 같은 방식이다. 부모가 덩어리를 드래그로 옮긴 뒤 체크를 누르면 `PUT /api/stories/{id}/versions/{versionId}/pages/{pageNo}/text-block-positions` `{"blocks": [{"index": 0, "x": 8.5, "y": 62.0}]}` → 200, 옮긴 뒤의 `textBlocks` 배열 전체. `index`는 `textBlocks` 순서(0부터), `x`·`y`는 받은 값과 같은 **덩어리 왼쪽 위 모서리**의 그림 전체 기준 0~100%다. 보낸 덩어리만 바뀌고 글(`paragraphs`, 가이드 질문 포함)·색과 보내지 않은 덩어리는 그대로다. 글·색·줄바꿈은 바꿀 수 없다. `REVIEWING`에서만(확정 뒤 `INVALID_STATUS_TRANSITION`). 그 버전의 그 쪽에만 저장되어 버전을 바꾸면 그 버전의 자리가 보이고, 확정한 뒤 함께 읽기(`/book`)에도 그대로 나온다. 다시 만들기로 새 버전이 생기면, 그림과 글이 그대로인 쪽(쪽별 그림만 다시의 나머지 쪽)은 옮긴 자리를 이어받고, 그림이나 글이 바뀐 쪽은 AI가 새로 정한 자리다. 오류: 덩어리가 없는 쪽(`textBlocks: null`) 404 `TEXT_BLOCKS_NOT_FOUND`, 없는 쪽 400 `PAGE_OUT_OF_RANGE`, 이 동화의 버전이 아님 404 `VERSION_NOT_FOUND`, 없는 덩어리 순번·같은 순번 두 번·덩어리 3개 이상·범위 밖 좌표 400 `VALIDATION_FAILED`.
  - 서버는 덩어리 크기(폭·높이)를 갖고 있지 않아 왼쪽 위 모서리가 0~100%인지만 본다. 덩어리가 그림 밖으로 삐져나가지 않게 하려면 프론트가 그린 크기(`getBoundingClientRect`)로 드래그 범위를 막는다(예: `x`는 0 ~ (100 - 덩어리 폭%), `y`는 0 ~ (100 - 덩어리 높이%)).
- 쪽 글의 `**콩닥콩닥**`은 의성어·의태어 강조 표시다. 굵게 등으로 바꿔 보여 준다.
- `soundWord`는 그 의성어·의태어를 그림 위 **소리 근원**(우는 소리는 얼굴, 굴러가는 자동차는 자동차) 옆에 띄울 조각과 색이다: `{text, color, pieces[{text, x, y, side}]}`. `text`는 별표를 뺀 말, `color`는 `#RRGGBB`, `pieces`는 1~2개다. 같은 두 글자가 반복되는 4글자 말(데굴데굴)은 근원 양옆 두 조각(`LEFT`·`RIGHT`), 나머지는 한 조각(`CENTER`). 옛 동화, 별표 말이 없는 쪽, 그림이 실패한 쪽, 놓을 곳이 없는 쪽은 `null`이고 그때는 아무것도 띄우지 않는다. 본문의 굵은 글씨는 그대로 둔다(같은 말이 글과 그림에 둘 다 보인다).
- **조각 자리 옮기기 (#100)**: 부모가 드래그로 옮긴 뒤 체크를 누르면 `PUT /api/stories/{id}/versions/{versionId}/pages/{pageNo}/sound-word-positions` `{"pieces": [{"index": 0, "x": 32.5, "y": 28.1}]}` → 200, 옮긴 뒤의 `soundWord`. `index`는 `soundWord.pieces` 순서(0부터), `x`·`y`는 그림 전체 기준 0~100%. 보낸 조각만 바뀌고 글·색·방향과 보내지 않은 조각은 그대로다. `REVIEWING`에서만(확정 뒤 `INVALID_STATUS_TRANSITION`). 그 버전의 그 쪽에만 저장되어 버전을 바꾸면 그 버전의 자리가 보이고, 확정한 뒤 함께 읽기(`/book`)에도 그대로 나온다. 다시 만들기로 새 버전이 생기면, 그림과 글이 그대로인 쪽(쪽별 그림만 다시의 나머지 쪽)은 옮긴 자리를 이어받고, 그림이나 글이 바뀐 쪽은 AI가 새로 정한 자리다. 오류: 의성어가 없는 쪽 404 `SOUND_WORD_NOT_FOUND`, 없는 쪽 400 `PAGE_OUT_OF_RANGE`, 이 동화의 버전이 아님 404 `VERSION_NOT_FOUND`, 없는 조각 순번·같은 순번 두 번·범위 밖 좌표 400 `VALIDATION_FAILED`.
  - 조각마다 그림 칸 안에 `position: absolute; left: x%; top: y%; transform: translate(-50%, -50%)`로 놓는다(`x`·`y`는 조각 **가운데**).
  - 글자 크기는 그림 칸 폭의 약 2.5%(`2.5cqw`), ±20% 안에서 정한다. 서버가 이 크기로 캐릭터·글 덩어리와 겹치지 않게 자리를 잡았다.
  - 글자색은 `color` 그대로 쓴다. 서버가 그 자리 배경과 구별되게 골랐다. 두꺼운 외곽선은 서버가 고른 대비를 덮으므로 쓰더라도 얇게.
  - `side`가 `LEFT`면 왼쪽으로, `RIGHT`면 오른쪽으로 살짝 기울이면 근원에서 퍼지는 느낌이 난다(각도는 프론트가 정함). 굵기 같은 모양도 프론트가 정한다(크기 범위 안에서).

## REV-02 다시 만들기

| 때 | API | 볼 것 |
|---|---|---|
| 다시 만들기 버튼 | `POST /api/stories/{id}/regenerate` | 202 `{status: "REQUESTED", saved, safety}` → GEN-01 |

```json
{ "scope": "IMAGES", "pages": [3, 5], "feedback": "3쪽 공룡을 더 웃게 해 주세요" }
```

- `scope` 3가지: `CHARACTER_STORY`(이야기·인물부터 다시), `TEXT`(글 다시), `IMAGES`(그림만 다시).
- `IMAGES`일 때만 `pages`로 쪽을 고른다(1~10, 비우면 전체). 다른 범위에서 `pages`를 보내면 400 `INVALID_PAGE_SELECTION`.
- `feedback`(요청 메모)은 300자. 위기 신호를 먼저 검사한다: `ASK_REVISE`면 `saved: false`이고 다시 만들지 않으며 횟수도 그대로(메모를 고치게 안내). `BLOCK`이면 ST-05.
- `regenerateRemaining`(남은 횟수, 처음 1번)이 0이면 버튼을 막는다. 넘기면 409 `REGENERATION_LIMIT_REACHED`.
- 다시 만들면 **지금 보고 있는 버전**에서 갈라진다.

## 버전 목록

| 때 | API | 볼 것 |
|---|---|---|
| 목록 | `GET /api/stories/{id}/versions` | `[{id, versionNo, parentVersionNo, title, scope, createdAt, current}]` |
| 이 버전 보기 | `PUT /api/stories/{id}/current-version` `{versionId}` | 200 PreviewResponse (바꾼 버전의 미리보기) |

버전 전환은 다시 만들기 횟수에 들어가지 않는다. `current: true`가 지금 보여 주는 버전이고, 확정하면 이 버전이 책이 된다.

## REV-04 확정

| 때 | API | 볼 것 |
|---|---|---|
| 이대로 확정 | `POST /api/stories/{id}/approve` `{feedback}` | 200 `{storyId, status: "COMPLETED", confirmedAt}` → LIB-02 또는 GDE-01 |

확정 후에는 다시 만들 수 없다.

확정 전 피드백 팝업의 답은 `feedback`에 담아 확정과 함께 보낸다. 확정과 같이 저장하고, 저장하지 못하면(400) 확정도 되지 않는다. 동화마다 하나만 남는다(확정은 한 번만 되므로 다시 보내면 409 `INVALID_STATUS_TRANSITION`).

```json
{"feedback": {"situationReflection": "WELL", "storySatisfaction": "SATISFIED", "readingIntent": "DEFINITELY", "comment": ""}}
```

| 필드 | 값 (코드: 화면 문구) |
|---|---|
| `situationReflection` (필수) | `WELL`: 잘 반영되었어요, `PARTLY`: 어느 정도 반영되었어요, `LACKING`: 아쉬운 부분이 있어요 |
| `storySatisfaction` (필수) | `SATISFIED`: 만족해요, `NEUTRAL`: 보통이에요, `DISSATISFIED`: 아쉬워요 |
| `readingIntent` (필수) | `DEFINITELY`: 꼭 읽어보고 싶어요, `MAYBE`: 기회가 되면 읽어보고 싶어요, `NOT_YET`: 아직 읽어볼 생각이 없어요 |
| `comment` (선택) | 500자까지. 빈 문자열이나 공백만 있으면 저장하지 않는다 |

- 선택 답은 코드로 보내는 것을 권한다. 지금처럼 화면 문구를 그대로 보내도 받는다(문구가 한 글자라도 다르면 400 `고를 수 없는 값이에요.`).
- 선택 답이 빠지면 400 `VALIDATION_FAILED`, `fields[0].field`가 `feedback.storySatisfaction`처럼 그 항목이다. 500자를 넘으면 `feedback.comment`.
- 본문 없이(또는 `feedback` 없이) 보내도 예전처럼 확정만 한다.
- **팝업은 계정마다 한 번.** `GET /api/me`의 `feedbackSubmitted.preview`가 true면(이 회원이 확정 전 피드백을 한 번이라도 저장했으면) 팝업 없이 `feedback` 없이 확정한다. 저장에 실패하면(400) false 그대로라 다음에 다시 띄운다.

---

## LIB-01 서재

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 / 탭 | `GET /api/stories?filter=ALL&page=0&size=20` | `items[]`(카드), `page`, `size`, `totalElements`, `hasNext` |
| 더 보기 | `page`를 1씩 올린다(`hasNext`가 false면 끝) | |

`filter`: `ALL`(기본), `CREATING`(만드는 중: `REQUESTED`, `GENERATING_TEXT`, `GENERATING_IMAGES`), `REVIEWING`(확인을 기다려요), `UNREAD`(아직 안 읽었어요), `READ`(함께 읽었어요), `FAILED`(만들지 못했어요). 탭 개수는 `GET /api/home`의 `counts`. 최근 수정 순.

**만들다 멈춘 임시저장 동화(`DRAFT`, `INTERVIEWING`, `CONFIRMING`)는 서재에 나오지 않는다.** `ALL`, `CREATING`, `totalElements`, `counts` 모두 빼고 센다. 임시저장 동화는 홈의 이어 만들기 목록에서 `filter=DRAFT`로 받는다.

**주제(상황 분류)로 거르기**: `category`를 붙인다. 여러 개면 되풀이한다(`?category=OTHER&category=SAFETY&category=FEAR`). `filter`와 함께 쓸 수 있고(`?filter=UNREAD&category=RULES`), 없으면 거르지 않는다. `totalElements`도 같은 기준. 상황을 아직 받지 않은 동화는 어느 `category`에도 들지 않는다. 없는 값은 400 `VALIDATION_FAILED`.

| 칩 | `category` |
|---|---|
| 친구 관계 | `FRIEND_CONFLICT` |
| 등원 · 적응 | `NEW_ENVIRONMENT` |
| 가족 | `FAMILY_CHANGE` |
| 떼쓰기 · 훈육 | `RULES` |
| 이별 · 죽음 | `SEPARATION` |
| 그 밖의 일 | `OTHER`, `SAFETY`, `FEAR` |

칩 숫자는 `GET /api/home`의 `counts.byCategory`(분류 8개가 모두 키로 있고 없으면 0, `filter=ALL`과 같은 기준이라 임시저장과 BLOCKED는 세지 않는다). '그 밖의 일'은 `OTHER + SAFETY + FEAR`를 더한다. 예: `{"FRIEND_CONFLICT": 2, "NEW_ENVIRONMENT": 1, "SEPARATION": 0, "SAFETY": 0, "RULES": 1, "FAMILY_CHANGE": 0, "FEAR": 0, "OTHER": 1}`

## LIB-02 동화 상세

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/stories/{id}` | `title, status, label, coverUrl, childDisplayName, situation{category, categoryLabel, timing}, summary, synopsis, pageCount, createdAt, confirmedAt, readCount, lastReadAt, canRead` |
| 함께 읽기 | `canRead`가 true일 때 RD-01 | |
| 대화 가이드 | GDE-01 (REVIEWING·COMPLETED) | |
| 이 동화 지우기 | `DELETE /api/stories/{id}` → 204 → 서재로 | |

- **"동화 줄거리"에는 `synopsis`를 보여 준다.** 해요체 2~3문장으로 동화 안에서 일어난 일만 담는다. 지금 보여 주는 버전(확정 전에는 미리보기 중인 버전, 확정 뒤에는 확정 버전)의 것이다. 버전이 없거나 줄거리가 생기기 전에 만든 동화는 null이니 그때는 줄거리 칸을 숨긴다.
- **`summary`는 줄거리가 아니다.** 인터뷰가 만든 "이번 이야기에서 나누고 싶은 것"(부모의 고민을 담은, 부모가 CRT-06에서 확인한 문장)이다. 보여 준다면 그 제목으로 따로 둔다. `synopsis`가 null일 때 `summary`로 대신 채우지 않는다.
- 지우기는 만드는 중(`REQUESTED`, `GENERATING_TEXT`, `GENERATING_IMAGES`)에는 안 된다(409 `INVALID_STATUS_TRANSITION`).
- 지운 동화는 모든 API에서 404 `STORY_NOT_FOUND`.
- BLOCKED 동화도 상세는 열린다(ST-05 재진입용).

## GDE-01 대화 가이드

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/stories/{id}/guide` | `beforeReading{intent, tips[]}`, `prompts[]{id, seq, afterPage, question, purpose, parentHint, sceneNote}`, `afterReading{bridgeQuestion, ifUndecided}` |

`parentHint`, `sceneNote`, `ifUndecided`는 null일 수 있다(`sceneNote`는 이 칸이 생기기 전에 만든 동화엔 없다). 미리보기 가이드 칸: 👆 옆 `sceneNote`(이 장면에서 일어난 일 + 이 질문으로 아이가 해 볼 수 있는 것), ❓ 옆 `question`, "아이가 대답할 때에는" 아래 `parentHint`. 미리보기(REVIEWING)와 확정 뒤(COMPLETED)에 지금 보여 주는 버전의 가이드를 준다. 그 밖의 상태면 409 `INVALID_STATUS_TRANSITION`. 함께 읽기(RD-01~03)는 확정 뒤에만 된다.

## RD-01 함께 읽기

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/stories/{id}/book` | `title, coverUrl, frontCoverUrl, backCoverUrl, pageCount, pages[]{pageNo, text, imageUrl, imageStatus, textPosition, textBlocks, soundWord, audioStatus, audioUrl}, prompts[]{id, afterPage, question, parentHint}` |
| 이어 읽기 확인 | `GET /api/stories/{id}/reading-sessions/resume` | 200 `{sessionId, lastPage, startedAt}`이면 "이어 읽을까요?", **204면 이어 읽을 것 없음** |
| 처음부터 읽기 | `POST /api/stories/{id}/reading-sessions` | 201 `{sessionId, lastPage: 0}` |
| 쪽 넘길 때마다 | `PUT /api/reading-sessions/{sessionId}/progress` `{page}` (1~10) | 204 |

`prompts[].afterPage`가 n이면 n쪽을 읽은 뒤 RD-02 대화 질문을 띄운다. 쪽 글은 미리보기처럼 `textBlocks` 자리에 얹고, 없으면(`null`) `textPosition` 자리에 얹는다.

## RD-02 대화 질문

| 때 | API |
|---|---|
| 이야기 나눴어요 | `PUT /api/reading-sessions/{sessionId}/dialogue/{promptId}` `{action: "TALKED"}` → 204 |
| 건너뛰기 | 같은 API `{action: "SKIPPED"}` → 204 |

같은 질문에 다시 누르면 마지막 값으로 바뀐다. `promptId`는 `book`의 `prompts[].id`.

## RD-03 다 읽었어요

| 때 | API |
|---|---|
| 마지막 쪽 뒤 | `POST /api/reading-sessions/{sessionId}/complete` `{feedback}` → 204 (두 번 불러도 204) |
| 다음 | GDE-01의 `afterReading`(읽은 뒤 질문)이나 서재로. 이 동화는 서재 `READ`(함께 읽었어요)로 옮겨진다 |

끝난 세션에 쪽 넘김을 보내면 409 `INVALID_STATUS_TRANSITION`. 다른 회원의 세션은 404 `READING_SESSION_NOT_FOUND`.

읽기 완료 피드백 팝업의 답은 `feedback`에 담아 보낸다. 끝내면서 그 세션과 동화에 저장하고, 저장하지 못하면(400) 끝내지도 않는다. 세션마다 처음 받은 피드백 하나만 남는다. 응답이 끊겨 다시 보내도 204이고 처음 값을 바꾸지 않는다.

**팝업은 계정마다 한 번.** `GET /api/me`의 `feedbackSubmitted.reading`이 true면(이 회원이 읽기 완료 피드백을 한 번이라도 저장했으면) 팝업 없이 `feedback` 없이 끝낸다. 저장에 실패하면 false 그대로다.

```json
{"feedback": {"childInterest": "HIGH", "conversationFlow": "NATURAL", "conversationHelpfulness": "VERY", "comment": ""}}
```

| 필드 | 값 (코드: 화면 문구) |
|---|---|
| `childInterest` (필수) | `HIGH`: 매우 흥미로워했어요, `MEDIUM`: 보통이었어요, `LOW`: 흥미를 보이지 않았어요 |
| `conversationFlow` (필수) | `NATURAL`: 자연스럽게 대화를 나눴어요, `USUAL`: 평소와 비슷했어요, `NONE`: 대화로 이어지지 않았어요 |
| `conversationHelpfulness` (필수) | `VERY`: 많은 도움이 되었어요, `SOMEWHAT`: 조금 도움이 되었어요, `NOT_MUCH`: 별로 도움이 되지 않았어요 |
| `comment` (선택) | 500자까지. 빈 문자열이나 공백만 있으면 저장하지 않는다 |

선택 답 형식, 400 응답, 본문 없이 보낼 때는 REV-04 확정 피드백과 같다.

---

## MY-01 내 정보

| 때 | API | 볼 것 |
|---|---|---|
| 들어올 때 | `GET /api/me`, `GET /api/children` | `email`, `emailNotify`, `kakaoLinked`, `hasPassword`, `storiesRemaining`(남은 동화 수, 무제한이면 null), `subscriptionAlert`(정식 출시 알림 신청 여부) / 아이 목록 |
| 이메일 알림 켜기·끄기 | `PUT /api/me/consents/email-notify` `{agreed: true}` | 204 |
| 아이 추가 | `POST /api/children` (CRT-03의 `profile`과 같은 본문) | 201 |
| 아이 정보 수정 | `PUT /api/children/{childId}` | 200 |
| 호칭 변경 | `PATCH /api/children/{childId}/display-name` `{displayName}` (1~30자) | 200 |
| 아이 삭제 | `DELETE /api/children/{childId}` | 204 (그 아이로 만든 동화는 남는다) |
| 비밀번호 변경 | `POST /api/me/password` `{currentPassword, newPassword}` | 204. `hasPassword`가 false(카카오 회원)면 버튼 대신 "비밀번호 만들기"(비밀번호 찾기 화면) |
| 로그아웃 | `POST /api/auth/logout` → 204 → `GET /api/auth/csrf` → LND-01 | |
| 탈퇴 | `POST /api/me/withdraw` `{currentPassword}`(카카오 회원은 `{}`) → 204 → `GET /api/auth/csrf` → LND-01 | |

아이 호칭(`displayName`)은 부모에게만 보이고 AI로 보내지 않는다. 다른 회원의 아이 id는 404 `CHILD_NOT_FOUND`.
