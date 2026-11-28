-- 동화 한 편(지금 보여 주는 버전)의 제목, 표지·쪽 그림 key, 쪽 글을 JSON 한 줄로. make.sh가 -v id=동화번호로 부른다
SELECT json_build_object(
    'id', s.id,
    'title', v.title,
    'cover', v.cover_key,
    'front', v.front_cover_key,
    'back', v.back_cover_key,
    'sheet', v.character_sheet_key,
    'pages', (SELECT json_agg(json_build_object('no', p.page_no, 'text', p.text, 'image', p.image_key)
                              ORDER BY p.page_no)
              FROM story_pages p WHERE p.version_id = v.id))
FROM stories s
JOIN story_versions v ON v.id = s.current_version_id
WHERE s.id = :id;
