-- 새 ERD(11/9 수정) 기준. Backend#56
-- 버전 하나에 가이드 하나라서 reading_guides의 칸을 story_versions로 합치고, 대화 질문(guide_prompts)은 버전을 바로 가리킨다.
-- 가이드가 없는 버전(옛 동화)은 가이드 칸이 null, before_tips는 빈 목록.
-- 운영 DB에 손으로 넣은 값이 있어도 실패하지 않게: 한 버전에 가이드가 여럿이면 id가 가장 큰 것을 옮기고,
-- 합친 뒤 한 버전 안에서 seq가 겹치면 그 버전의 질문만 (가이드 id, seq, id) 순서로 1부터 다시 매긴다.

-- ───────── 가이드 칸: reading_guides → story_versions ─────────
ALTER TABLE story_versions
    ADD COLUMN synopsis         text,
    ADD COLUMN before_intent    text,
    ADD COLUMN before_tips      jsonb NOT NULL DEFAULT '[]',
    ADD COLUMN bridge_question  text,
    ADD COLUMN if_undecided     text;

UPDATE story_versions v
SET synopsis        = g.synopsis,
    before_intent   = g.before_intent,
    before_tips     = CASE WHEN jsonb_typeof(g.before_tips) = 'array' THEN g.before_tips ELSE '[]'::jsonb END,
    bridge_question = g.bridge_question,
    if_undecided    = g.if_undecided
FROM (SELECT DISTINCT ON (version_id) version_id, synopsis, before_intent, before_tips, bridge_question, if_undecided
      FROM reading_guides
      ORDER BY version_id, id DESC) g
WHERE g.version_id = v.id;

-- ───────── 대화 질문: guide_id → version_id ─────────
ALTER TABLE guide_prompts ADD COLUMN version_id bigint;

UPDATE guide_prompts p
SET version_id = g.version_id
FROM reading_guides g
WHERE g.id = p.guide_id;

-- 다시 매길 때 순서를 보려고 guide_id를 잠시 남긴다. 옛 UNIQUE (guide_id, seq)는 다시 매기는 중에 걸릴 수 있어 먼저 지운다
ALTER TABLE guide_prompts DROP CONSTRAINT IF EXISTS guide_prompts_guide_id_seq_key;

UPDATE guide_prompts p
SET seq = r.rn
FROM (SELECT id, row_number() OVER (PARTITION BY version_id ORDER BY guide_id, seq, id) AS rn
      FROM guide_prompts
      WHERE version_id IN (SELECT version_id FROM guide_prompts GROUP BY version_id, seq HAVING count(*) > 1)) r
WHERE r.id = p.id;

ALTER TABLE guide_prompts ALTER COLUMN version_id SET NOT NULL;
ALTER TABLE guide_prompts
    ADD CONSTRAINT guide_prompts_version_id_fkey FOREIGN KEY (version_id) REFERENCES story_versions (id);
-- guide_id를 지우면 reading_guides로 가는 FK도 함께 지워진다
ALTER TABLE guide_prompts DROP COLUMN guide_id;
ALTER TABLE guide_prompts ADD CONSTRAINT guide_prompts_version_id_seq_key UNIQUE (version_id, seq);

DROP TABLE reading_guides;
