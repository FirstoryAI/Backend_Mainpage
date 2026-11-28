#!/usr/bin/env bash
# 동화 한 편을 PDF로 만든다. compose 폴더(deploy/ec2)에서 ubuntu 사용자로 실행한다.
#
#   bash story-pdf/make.sh 37
#
# DB에서 지금 보여 주는 버전의 제목·쪽 글·그림 key를 읽고, AI 워커 컨테이너(S3 접근, 글꼴, Pillow가 있다)에서
# 그림을 받아 PDF로 합친다. PDF는 버킷의 exports/에 올리고 10분 동안 열리는 내려받기 주소를 찍는다.
# 회원의 아이 정보와 부모 입력이 들어 있으니 내부 확인용으로만 쓴다.
set -euo pipefail

ID="${1:-}"
if [[ ! "$ID" =~ ^[0-9]+$ ]]; then
    echo "동화 번호를 숫자로 적어 주세요: bash story-pdf/make.sh 37" >&2
    exit 2
fi

HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/.."

STORY_JSON="$(docker compose exec -T postgres psql -U firstory -d firstory -At -v ON_ERROR_STOP=1 -v id="$ID" \
    -f - < "$HERE/story.sql")"
if [[ -z "$STORY_JSON" ]]; then
    echo "${ID}번 동화가 없거나 아직 만들어진 버전이 없어요." >&2
    exit 1
fi

echo "${ID}번 동화를 PDF로 만드는 중이에요..."
docker compose exec -T -e STORY_JSON="$STORY_JSON" ai python -c "$(cat "$HERE/make_pdf.py")"
