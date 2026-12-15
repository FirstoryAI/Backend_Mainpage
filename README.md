# FIRSTORY · Backend

부모가 아이와 나누기 어려운 이야기를 **AI 인터뷰로 정리해, 우리 아이만을 위한 10쪽 동화로 만들어 주는** 웹 서비스의 백엔드입니다.
부모는 상황을 몇 가지 고르고 AI의 질문에 답하면, 아이의 특성을 담은 캐릭터가 주인공이 되어 함께 읽으며 자연스럽게 대화를 시작할 수 있습니다.

![Java](https://img.shields.io/badge/Java_21-007396?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_4.1-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?style=flat-square&logo=flyway&logoColor=white)
![Docker](https://img.shields.io/badge/Docker_Compose-2496ED?style=flat-square&logo=docker&logoColor=white)
![AWS](https://img.shields.io/badge/AWS_EC2·S3-FF9900?style=flat-square&logo=amazonwebservices&logoColor=white)
![OpenAI](https://img.shields.io/badge/OpenAI-412991?style=flat-square&logo=openai&logoColor=white)

<br>

## 1. 프로젝트 개요

동생이 생겼을 때, 친구와 다퉜을 때, 이사나 입학을 앞두었을 때. 부모는 **"이 이야기를 아이에게 어떻게 꺼내야 할지"** 막막합니다.
시중 그림책은 우리 아이의 상황과 딱 맞지 않고, 직접 이야기를 지어 주기에는 시간도 방법도 부족합니다.

FIRSTORY는 이 문제를 세 단계로 풉니다.

- **이야기 정리** — 상황·아이 정보·전하고 싶은 말을 고르면, AI가 최대 15개의 질문으로 부모의 생각을 함께 정리합니다.
- **맞춤 동화** — 인터뷰 결과로 아이를 닮은 주인공이 나오는 10쪽 동화를 만들고, 부모가 검토하며 직접 수정하거나 다시 만들 수 있도록 합니다.
- **함께 읽기** — 쪽마다 아이에게 던질 대화 질문과 읽기 전후 가이드를 함께 주어 부모가 아이와 부드럽게 대화할 수 있도록 이끕니다.

<br>

## 2. 서비스 아키텍처

![서비스 아키텍처](docs/Firstory%20서비스%20아키텍처.jpg)

| 구성                              | 역할                                                          |
|---------------------------------|-------------------------------------------------------------|
| **React (Vercel)**              | 웹 프론트엔드. `/api` 요청을 백엔드로 프록시해 세션 쿠키가 프론트 도메인에 남도록 함         |
| **Caddy**                       | HTTPS 인증서 자동 발급, 외부에서 들어오는 유일한 문                            |
| **Spring Boot **                | 인증·이용권·동화 상태 관리·생성 진행 확인·그림 전달                              |
| **AI 워커 (FastAPI + LangGraph)** | 인터뷰, 동화 생성, 부분 재생성. 내부망 전용, Spring만 호출 (`X-Internal-Token`) |
| **PostgreSQL**                  | 운영 데이터와 로그인 세션(Spring Session JDBC) 저장                      |
| **Amazon S3**                   | 그림·음성 파일. 버킷은 공개하지 않고 백엔드 그림 API로만 내려줌                      |
| **GitHub Actions**              | `main`에 합치면 OIDC로 AWS 역할을 받아 SSM 명령으로 EC2에서 빌드·재시작          |

<br>

## 3. 핵심 기능

```
가입 ─▶ 동화 만들기 (상황 → 아이 → 전하고 싶은 말) ─▶ AI 인터뷰 ─▶ 생성 전 확인
     ─▶ 생성 (약 3~4분) ─▶ 미리보기·다시 만들기 ─▶ 확정 ─▶ 서재 ─▶ 함께 읽기 ─▶ 피드백
```

| 기능 | 설명                                                                                    |
|---|---------------------------------------------------------------------------------------|
| **회원가입 · 로그인** | 이메일 인증 후 이메일 가입 또는 카카오 로그인. 세션 로그인 방식 사용                                              |
| **아이 프로필** | 생년월·성향·좋아하는 것 등 수집. "다음에도 이 아이 정보로 만들기"를 골랐을 때만 저장하고, 동화는 항상 그 시점의 스냅샷으로 만듦           |
| **동화 만들기 입력** | 상황 분류 8종·지난 일/앞으로 겪을 일·아이 반응과 감정·전하고 싶은 말 등 작성                                        |
| **AI 인터뷰** | 부모 답변마다 다음 질문과 추천 질문을 정리해 화면에 전달. 최대 15개, 언제든 건너뛰기 가능. 끝나면 AI가 정리한 요약을 부모가 직접 고칠 수 있음 |
| **비동기 동화 생성** | 생성 요청은 바로 응답하고, 서버의 폴러가 5초마다 AI 진행 상황을 확인해 DB에 반영. 화면은 DB만 조회                         |
| **검토 · 부분 다시 만들기** | 캐릭터와 이야기 / 글만 / 그림만(쪽 선택) 다시 만들기. 버전은 지우지 않고 되돌리기·앞으로 가기 가능. 의성어 조각 위치를 옮기면 버전별로 저장   |
| **서재 · 홈** | 만드는 중 / 검토 중 / 안 읽음 / 읽음 / 실패 / 임시저장 필터, 상황 분류 필터로 나눔.                                |
| **함께 읽기** | 읽기 세션(이어 읽기), 쪽 넘김, 쪽별 대화 질문에 "이야기 나눴어요 / 넘어갈게요" 기록, 낭독 음성                            |
| **피드백 · 알림** | 확정 전·읽기 완료 후 피드백을 완료 처리와 같은 트랜잭션에 저장. 생성 완료·실패 시 이메일 알림(수신 동의한 회원만)                   |
| **동화 이용권 · 베타 초대** | 처음 생성할 때만 이용권 1회 차감(다시 만들기·다시 시도는 무료). 초대 링크·사전 연락 이메일별 무료 이용권과 기한, 재가입 시 이전 이용권 이어받기 |

<br>

## 4. AI 연동 설계

### 4-1. 트랜잭션 밖에서 AI 호출

AI 응답은 최대 35초까지 걸릴 수 있어, 트랜잭션 안에서 부르면 DB 커넥션을 오래 붙잡습니다. 모든 AI 호출을 세 단계로 나눴습니다.

```
① 트랜잭션: 조회·검증  →  ② 트랜잭션 밖: AI 호출  →  ③ 새 트랜잭션: 동화를 잠가 다시 읽고 상태 확인 후 저장
```

- `AiClient` 구현은 트랜잭션 안에서 불리면 예외를 던집니다(`TransactionGuard`). 실수로 규칙을 어기면 테스트에서 바로 드러납니다
- AI 호출이 실패하면 아무것도 저장하지 않고, 이미 차감한 이용권은 되돌립니다
- 메일 발송과 카카오 API 호출도 같은 규칙을 따릅니다

### 4-2. 비동기 생성과 폴러

```
POST /confirm ──▶ AI에 생성 요청 (바로 응답) ──▶ GenerationRun = RUNNING
                                                     │
GenerationPoller (5초마다) ◀────────────────────────┘
  ├ FOR UPDATE SKIP LOCKED 로 실행 최대 20개를 짧게 잡음
  ├ 트랜잭션 밖에서 AI 상태 조회
  └ 다시 잠가 아직 RUNNING일 때만 저장 → 서버가 여러 대여도 한 번만 반영

GET /generation ──▶ DB만 읽음 (AI를 부르지 않음)
```

- 단계(글 설계 → 글쓰기 → 그림 → 마무리)는 앞으로만 진행하고, 15분이 지나면 실패로 처리합니다
- 결과는 파일 경로(`stories/{storyId}/` 아래인지)·쪽 수·결과 위기 신호를 검사한 뒤 한 트랜잭션에서 버전·페이지·가이드로 저장합니다
- 그림만 다시 만들면 바뀌지 않은 쪽은 이전 파일을 그대로 가리켜, 파일을 복사하지 않습니다

### 4-3. 위기 신호와 아이 안전

부모가 쓴 글(입력 폼, 인터뷰 답변, 요약 수정, 다시 만들기 메모)과 완성된 동화 본문을 AI가 4단계로 판단합니다.

| 단계 | 대응 |
|---|---|
| `OK` | 그대로 진행 |
| `SENSITIVE` | 동화 분위기 선택 화면으로 안내 |
| `REVISE` | 다시 써 달라고 안내하고, 2번째에 차단 |
| `CRISIS` | 바로 차단하고 도움 안내 화면(아동 안전) 표시 |

- 다시 쓰기 안내나 차단일 때는 **입력을 저장하지도, AI 생성 그래프로 보내지도 않습니다**
- 지금 만들지 않는 주제(이별·죽음)는 설정으로 막고, 막은 주제는 차단 횟수에 넣지 않습니다
- 완성 본문이 위험하면 버전을 만들지 않고 실패 처리하며, 부모의 횟수에는 넣지 않습니다

### 4-4. 장애에 강한 연결

- AI 오류를 세 가지(`AI_UNAVAILABLE`, `AI_BUSY`, `AI_STATE_MISMATCH`)로 바꿔 화면이 대응할 수 있게 함
- 확정은 백엔드에 먼저 저장하고 AI 알림은 그 뒤에 보내, AI가 실패해도 확정은 유지
- AI 연결이 잠시 끊기면 폴러가 다음 주기에 다시 확인하고, 실행 하나의 실패가 다른 실행을 막지 않음
- `firstory.ai.mode=fake`로 AI 서버 없이도 전체 흐름(인터뷰, 생성 단계, 실제 PNG 그림, 장애 상황)을 재현



<br>

## 5. 기술 스택

| 영역 | 사용 기술                                                                                   |
|---|-----------------------------------------------------------------------------------------|
| Language / Framework | Java 21, Spring Boot 4.1 (Web MVC, Validation, Security 7, Data JPA), Lombok            |
| Database | PostgreSQL, Flyway, Hibernate 7                                                         |
| 인증 | Spring Security 7 + Spring Session JDBC, remember-me(persistent token), 카카오 로그인         |
| AI 연동 | AI 워커(FastAPI · LangGraph)를 RestClient로 호출. 모델은 OpenAI(글·그림), ElevenLabs(음성)            |
| 파일 저장소 | Amazon S3                                                                               |
| 메일 | Spring Mail(SMTP), HTML 템플릿 + 글자 메일 함께 발송                                               |
| API 문서 | springdoc-openapi (Swagger UI)                                                          |
| 인프라 | Docker Compose (Caddy · Spring · AI 워커 · PostgreSQL) on EC2, GitHub Actions(OIDC · SSM) |
| 연동 프론트엔드 | React, Vercel 배포                                                                        |

<br>

## 6. API

```
만들기   DRAFT → INTERVIEWING → CONFIRMING
생성     REQUESTED → GENERATING_TEXT → GENERATING_IMAGES → REVIEWING → COMPLETED
되돌림   REVIEWING → REQUESTED (다시 만들기)   ·   FAILED → REQUESTED (다시 시도)
차단     위기 신호면 어느 입력 단계에서든 → BLOCKED
```

| 도메인 | 대표 엔드포인트 | 설명 |
|---|---|---|
| Auth | `POST /api/auth/email/send-code`, `/email/verify`, `/signup`, `/login` | 이메일 인증, 가입, 로그인, 비밀번호 찾기 |
| Auth | `POST /api/auth/kakao/login`, `/kakao/signup` | 카카오 로그인·가입 |
| Me | `GET /api/me`, `POST /api/me/password`, `/withdraw` | 내 정보(남은 이용권), 비밀번호 변경, 탈퇴, 알림 설정 |
| Child | `GET·POST /api/children`, `GET /api/children/options` | 아이 프로필, 선택지(성향·좋아하는 것) |
| Story | `POST /api/stories`, `PUT /{id}/situation · child · message · summary · tone` | 동화 만들기 입력, 생성 전 확인 수정 |
| Interview | `POST /api/stories/{id}/interview/start`, `/answer` | AI 인터뷰 (답변 카드, 건너뛰기) |
| Generation | `POST /api/stories/{id}/confirm`, `GET /generation` | 생성 요청, 진행 단계 조회 |
| Review | `GET /preview`, `POST /regenerate`, `PUT /current-version`, `POST /approve`, `/retry` | 미리보기, 부분 다시 만들기, 버전 전환, 확정, 다시 시도 |
| Image | `GET /versions/{vId}/pages/{n}/image`, `/audio`, `/cover`, `/front-cover`, `/back-cover` | 그림·음성 전달 (소유자 확인 후 스트리밍) |
| Library | `GET /api/home`, `GET /api/stories`, `GET /api/stories/{id}` | 홈, 서재(필터·상황 분류), 상세 |
| Guide | `GET /api/stories/{id}/guide` | 대화 가이드 |
| Reading | `POST /api/stories/{id}/reading-sessions`, `PUT /api/reading-sessions/{sId}/progress · dialogue/{pId}`, `POST /complete` | 함께 읽기, 대화 기록, 읽기 완료 피드백 |
| Invite | `GET /api/invite/{code}` | 베타 초대 링크 |


<br>

## 7. 팀

| 역할 | 담당       |
|----|----------|
| BE | 김고은, 이어진 |
| FE | 박서연, 차민상 |
| PM | 이영서, 정민규 |
| DE | 박윤서, 홍지영 |
