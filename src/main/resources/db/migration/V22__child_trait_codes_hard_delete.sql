-- 새 ERD(11/9 수정) 기준. Backend#55
-- 아이 성향을 child_traits 테이블에서 children.trait_codes(jsonb 목록)로 옮기고, 아이 삭제를 실제 삭제로 바꾼다(deleted_at 없음).
-- 운영 DB에 손으로 넣은 값이 있어도 실패하지 않게: 겹치는 성향은 한 번만, 순서는 Trait 선언 순서(모르는 값은 뒤에 이름순).

-- ───────── 성향: child_traits → children.trait_codes ─────────
ALTER TABLE children ADD COLUMN trait_codes jsonb NOT NULL DEFAULT '[]';

UPDATE children c
SET trait_codes = t.codes
FROM (SELECT child_id,
             jsonb_agg(trait_code ORDER BY array_position(
                     ARRAY['SENSITIVE', 'CAUTIOUS', 'SHY', 'ACTIVE', 'CURIOUS', 'STUBBORN', 'OTHER']::varchar[],
                     trait_code) NULLS LAST, trait_code) AS codes
      FROM (SELECT DISTINCT child_id, trait_code FROM child_traits WHERE trait_code IS NOT NULL) d
      GROUP BY child_id) t
WHERE t.child_id = c.id;

DROP TABLE child_traits;

-- ───────── 이미 소프트 삭제된 아이: 동화 연결을 끊고 행을 지운다 ─────────
-- 동화 내용은 story_inputs.child_snapshot으로 만들므로 영향이 없다. 지운 동화(stories.deleted_at)도 함께 끊는다
UPDATE stories SET child_id = NULL
WHERE child_id IN (SELECT id FROM children WHERE deleted_at IS NOT NULL);

DELETE FROM children WHERE deleted_at IS NOT NULL;

-- deleted_at을 쓰던 부분 인덱스를 일반 인덱스로 바꾸고 칸을 지운다
DROP INDEX IF EXISTS ix_children_user;
ALTER TABLE children DROP COLUMN deleted_at;
CREATE INDEX ix_children_user ON children (user_id);
