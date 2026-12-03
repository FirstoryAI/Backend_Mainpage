-- 새 ERD(11/9 수정) 기준. Backend#57
-- 저장만 하고 쓰지 않거나 다른 칸으로 셀 수 있는 칸을 지운다. 지운 값은 되돌릴 수 없다.
--   stories.title             → 현재 버전(current_version_id)의 story_versions.title
--   stories.regenerate_count  → generation_runs에서 trigger_type = 'REGENERATE'인 실행 수
--   interview_turns.answered_at, safety_flags.detected_at, reading_sessions.started_at → created_at·updated_at
--   generation_runs.started_at → created_at (15분 시간 초과 기준), finished_at → updated_at
--   safety_flags.occurrence_no → 세기 (OUTPUT은 차단 횟수에 넣지 않음)

-- ───────── 동화 ─────────
ALTER TABLE stories
    DROP COLUMN title,
    DROP COLUMN regenerate_count;

ALTER TABLE story_inputs DROP COLUMN final_context;

ALTER TABLE interview_turns
    DROP COLUMN context_update,
    DROP COLUMN answered_at;

-- ───────── 위기 신호 ─────────
-- UNIQUE (story_id, level, occurrence_no)는 occurrence_no와 함께 지운다. 동화별로 세는 쿼리용 인덱스를 대신 둔다
ALTER TABLE safety_flags DROP CONSTRAINT IF EXISTS safety_flags_story_level_occurrence_key;
ALTER TABLE safety_flags
    DROP COLUMN occurrence_no,
    DROP COLUMN user_response,
    DROP COLUMN detected_at;
CREATE INDEX ix_safety_flags_story_level ON safety_flags (story_id, level);

-- ───────── 생성 실행 ─────────
DROP INDEX IF EXISTS ix_generation_runs_running;
ALTER TABLE generation_runs
    DROP COLUMN langsmith_trace_id,
    DROP COLUMN input_tokens,
    DROP COLUMN output_tokens,
    DROP COLUMN image_count,
    DROP COLUMN started_at,
    DROP COLUMN finished_at;
CREATE INDEX ix_generation_runs_running ON generation_runs (created_at) WHERE status = 'RUNNING';

-- ───────── 쪽 ─────────
ALTER TABLE story_pages DROP COLUMN image_prompt;

-- ───────── 읽기 ─────────
DROP INDEX IF EXISTS ix_reading_sessions_story;
ALTER TABLE reading_sessions DROP COLUMN started_at;
CREATE INDEX ix_reading_sessions_story ON reading_sessions (story_id, created_at DESC);
