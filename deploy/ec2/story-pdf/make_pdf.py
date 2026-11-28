"""동화 한 편을 PDF로. AI 워커 컨테이너 안에서 돈다 (make.sh가 부른다).

입력: 환경 변수 STORY_JSON (story.sql 결과). 그림은 AI 워커의 storage(S3 또는 로컬)에서 읽는다.
출력: 표지 → 1~10쪽(그림 + 아래에 글) → 뒤표지 PDF를 exports/story-{id}-{시각}.pdf로 저장하고,
      S3면 10분 동안 열리는 내려받기 주소를 찍는다.
그림에는 글이 없다(앱은 글을 그림 위에 따로 얹는다). 여기서는 서비스 글꼴로 그림 아래에 글을 넣는다.
본문의 **말**(의성어 표시)은 별표만 빼고 쓴다.
"""
import io
import json
import os
import sys
import time

from PIL import Image, ImageDraw, ImageFont

from firstory import storage
from firstory.nodes.layout import FONT_PATH

PAGE_W = 1920          # 쪽 그림 폭 (1920x1088)
MARGIN = 96
FONT_PX = 46
LINE_GAP = 1.6
BG = (255, 249, 244)   # 앱 바탕색 #FFF9F4
INK = (68, 68, 68)


def load(key):
    if not key:
        return None
    try:
        return Image.open(io.BytesIO(storage.read_bytes(key))).convert("RGB")
    except Exception as e:  # noqa: BLE001 — 그림 하나가 없어도 나머지로 만든다
        print(f"  그림을 읽지 못해 건너뜀: {key.rsplit('/', 1)[-1]} ({type(e).__name__})", file=sys.stderr)
        return None


def wrap(draw, text, font, width):
    lines = []
    for para in text.replace("**", "").splitlines() or [""]:
        line = ""
        for ch in para:
            if draw.textlength(line + ch, font=font) > width and line:
                # 띄어쓰기에서 끊을 수 있으면 거기서
                cut = line.rfind(" ")
                if cut > 0:
                    lines.append(line[:cut])
                    line = line[cut + 1:] + ch
                else:
                    lines.append(line)
                    line = ch
            else:
                line += ch
        lines.append(line)
    return lines


def fit_width(img, width=PAGE_W):
    if img.width == width:
        return img
    return img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)


def page_with_text(img, text, font):
    img = fit_width(img) if img else Image.new("RGB", (PAGE_W, 1088), (238, 234, 230))
    probe = ImageDraw.Draw(Image.new("RGB", (1, 1)))
    lines = wrap(probe, text, font, PAGE_W - MARGIN * 2)
    line_h = round(FONT_PX * LINE_GAP)
    text_h = MARGIN + line_h * len(lines) + MARGIN // 2
    page = Image.new("RGB", (PAGE_W, img.height + text_h), BG)
    page.paste(img, (0, 0))
    draw = ImageDraw.Draw(page)
    y = img.height + MARGIN // 2 + (MARGIN // 2)
    for line in lines:
        w = draw.textlength(line, font=font)
        draw.text(((PAGE_W - w) / 2, y), line, font=font, fill=INK)
        y += line_h
    return page


def on_background(img, height=None):
    """표지처럼 폭이 다른 그림은 바탕 위 가운데에 놓아 쪽과 폭을 맞춘다."""
    if img.width == PAGE_W:
        return img
    scale = min(1.0, (height or img.height) / img.height)
    img = img.resize((round(img.width * scale), round(img.height * scale)), Image.LANCZOS)
    canvas = Image.new("RGB", (PAGE_W, max(img.height, height or 0) + MARGIN * 2), BG)
    canvas.paste(img, ((PAGE_W - img.width) // 2, (canvas.height - img.height) // 2))
    return canvas


def main():
    story = json.loads(os.environ["STORY_JSON"])
    font = ImageFont.truetype(str(FONT_PATH), FONT_PX, layout_engine=ImageFont.Layout.BASIC)
    pages = []

    cover = load(story.get("cover")) or load(story.get("front")) or load(story.get("sheet"))
    if cover:
        pages.append(on_background(cover, 1088))
    for p in story.get("pages") or []:
        pages.append(page_with_text(load(p.get("image")), p.get("text") or "", font))
        print(f"  {p['no']}쪽", file=sys.stderr)
    back = load(story.get("back"))
    if back:
        pages.append(on_background(back))
    if not pages:
        sys.exit("넣을 쪽이 없어요")

    buf = io.BytesIO()
    pages[0].save(buf, "PDF", save_all=True, append_images=pages[1:], resolution=150)
    key = f"exports/story-{story['id']}-{time.strftime('%Y%m%d-%H%M%S')}.pdf"
    storage.write_bytes(key, buf.getvalue())
    print(f"만들었어요: {key} ({len(pages)}쪽, {len(buf.getvalue()) // 1024}KB)")
    if storage._use_s3():
        url = storage._s3().generate_presigned_url(
            "get_object", Params={"Bucket": storage.config.s3_bucket, "Key": key}, ExpiresIn=600)
        print("내려받기 주소 (10분 동안만 열려요. 공유하지 마세요):")
        print(url)


if __name__ == "__main__":
    main()
