#!/usr/bin/env python3
"""3.0.16: subtitled video clips drawn from scratch (nothing copyrighted), with each line's first and last
frame known exactly — the video engines' bench.

Every clip is the subtitle area of a 1280x720 video (1280x216, as VideoSubFinder crops it), 23.976 fps,
encoded with x264 (the compression noise of a real release). Arabic lines with a dark outline (the
reports' pink shaded anime style, or white) over scenes that MOVE behind them: legs walking, hair
swaying, a car and its plate passing, crew names changing, a camera pan, a white flash, a hard cut —
and the cases where the screen really changes: a line replaced in place on a still scene, a line added
above another, two lines back to back with no gap.

Usage: make_clips.py OUT_DIR  → OUT_DIR/<clip>.mp4 and OUT_DIR/truth.json
truth: [{clip, frames, lines: [{text, first, last, row}]}]   (frames inclusive, row 0 = bottom line)
"""
import json, math, os, random, subprocess, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont, features

assert features.check('raqm'), "needs libraqm for Arabic shaping"
OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
W, H = 1280, 216
FPS = '24000/1001'
SERIF = ImageFont.truetype('/usr/share/fonts/truetype/freefont/FreeSerifBold.ttf', 50)
SANS = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 44)
ROW_Y = [H - 52, H - 112]  # baseline centres of the bottom line and of a line above it


def line_box(text, row, style):
    """The line's box in the area (x0, y0, x1, y1), outline included."""
    xy = (W // 2, ROW_Y[row])
    d = ImageDraw.Draw(Image.new('RGB', (W, H)))
    if style == 'white':
        return list(d.textbbox(xy, text, font=SANS, anchor='mm', direction='rtl', language='ar', stroke_width=4))
    return list(d.textbbox(xy, text, font=SERIF, anchor='mm', direction='rtl', language='ar', stroke_width=5))


def draw_line(img, text, row, style):
    """A subtitle line, centred: the reports' pink shaded style (calligraphic, shaded fill, outline, drop
    shadow) or white with a black outline."""
    xy = (W // 2, ROW_Y[row])
    if style == 'white':
        ImageDraw.Draw(img).text(xy, text, font=SANS, fill=(255, 255, 255), anchor='mm', direction='rtl',
                                 language='ar', stroke_width=4, stroke_fill=(0, 0, 0))
        return
    kw = dict(font=SERIF, anchor='mm', direction='rtl', language='ar')
    shadow = Image.new('L', (W, H), 0)
    ImageDraw.Draw(shadow).text((xy[0] + 5, xy[1] + 6), text, fill=255, stroke_width=5, stroke_fill=255, **kw)
    img.paste((0, 0, 0), (0, 0), shadow.filter(ImageFilter.GaussianBlur(1.2)))
    outline = Image.new('L', (W, H), 0)
    ImageDraw.Draw(outline).text(xy, text, fill=255, stroke_width=5, stroke_fill=255, **kw)
    img.paste((8, 6, 6), (0, 0), outline)
    fill = Image.new('L', (W, H), 0)
    ImageDraw.Draw(fill).text(xy, text, fill=255, **kw)
    box = fill.getbbox() or (0, 0, W, H)
    grad = Image.new('RGB', (W, H))
    gd = ImageDraw.Draw(grad)
    top, bottom = (240, 216, 212), (198, 166, 160)
    for yy in range(H):
        t = min(1.0, max(0.0, (yy - box[1]) / max(1, box[3] - box[1])))
        gd.line([(0, yy), (W, yy)], fill=tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    img.paste(grad, (0, 0), fill)


# ---------------------------------------------------------------- scenes: frame k → the background
def scene_walk(k, rnd):
    """Wooden floor; two legs walking right to left through the subtitle, black shoes with a white shine."""
    img = Image.new('RGB', (W, H), (150, 92, 112))
    d = ImageDraw.Draw(img)
    for x in range(-200, W, 70):
        d.line([(x + (k * 2) % 70, 0), (x + 120 + (k * 2) % 70, H)], fill=(120, 70, 92), width=3)
    for leg in range(2):
        x = 1100 - (k * 9) % 1400 + leg * 130
        lift = int(18 * math.sin(k / 3.0 + leg * math.pi))
        d.rectangle([x, 0, x + 46, 150 - lift], fill=(245, 245, 240) if leg else (22, 22, 28))
        d.ellipse([x - 30, 128 - lift, x + 62, 176 - lift], fill=(16, 14, 18))
        d.line([(x + 8, 140 - lift), (x + 12, 152 - lift)], fill=(250, 250, 250), width=4)
    return img.filter(ImageFilter.GaussianBlur(0.7))


def scene_hair(k, rnd):
    """Cream wall; long dark hair swaying across the subtitle's right half."""
    img = Image.new('RGB', (W, H), (246, 238, 206))
    d = ImageDraw.Draw(img)
    for s in range(9):
        x0 = 700 + s * 26 + int(30 * math.sin(k / 5.0 + s * 0.7))
        x1 = x0 + int(40 * math.sin(k / 7.0 + s))
        d.line([(x0, 0), (x1, H)], fill=(28, 26, 40), width=7 + s % 3 * 3)
    d.ellipse([140, 20, 330, 230], fill=(226, 204, 186))
    return img.filter(ImageFilter.GaussianBlur(0.8))


def scene_car(k, rnd):
    """A car front passing behind: grille bars, chrome, a white number plate with dark letters."""
    img = Image.new('RGB', (W, H), (96, 120, 80))
    d = ImageDraw.Draw(img)
    x = 1500 - k * 7
    d.rectangle([x, 10, x + 900, H], fill=(40, 46, 50))
    for g in range(12):
        d.rectangle([x + 120 + g * 50, 20, x + 136 + g * 50, 90], fill=(200, 204, 210))
    d.rectangle([x + 300, 96, x + 560, 150], fill=(245, 245, 245), outline=(20, 20, 20), width=4)
    d.text((x + 430, 123), '34 SNU 3510', font=SANS, fill=(20, 20, 24), anchor='mm')
    d.rectangle([x + 200, 96, x + 230, 170], fill=(220, 222, 226))
    d.rectangle([x + 640, 96, x + 670, 170], fill=(220, 222, 226))
    return img.filter(ImageFilter.GaussianBlur(0.8))


def scene_credits(k, rnd):
    """A dark face close-up with crew names in white serif that change every 40 frames."""
    img = Image.new('RGB', (W, H), (60, 40, 36))
    d = ImageDraw.Draw(img)
    d.ellipse([300, -200, 1000, 300], fill=(150, 104, 90))
    names = [('Sanat Yönetmeni', 'İsmail Durmaz'), ('Yapım Koordinatörü', 'Damla Güneş'), ('Saç Tasarım', 'Mustafa Gümüş')]
    a, b = names[(k // 40) % len(names)]
    for cx in (220, 1060):
        d.text((cx, 70), a, font=ImageFont.truetype('/usr/share/fonts/truetype/freefont/FreeSerif.ttf', 26), fill=(235, 235, 235), anchor='mm')
        d.text((cx, 110), b, font=ImageFont.truetype('/usr/share/fonts/truetype/freefont/FreeSerifBold.ttf', 40), fill=(250, 250, 250), anchor='mm')
    return img.filter(ImageFilter.GaussianBlur(0.6))


def scene_pan(k, rnd, _cache={}):
    """A busy town panning left (the whole background moves every frame)."""
    if 'town' not in _cache:
        r = random.Random(7)
        t = Image.new('RGB', (W * 3, H), (150, 140, 132))
        d = ImageDraw.Draw(t)
        roofs = [(190, 176, 170), (120, 100, 96), (200, 160, 150), (96, 112, 90), (230, 220, 214), (140, 92, 80)]
        for _ in range(4200):
            x, y = r.randint(-10, W * 3), r.randint(-6, H)
            d.rectangle([x, y, x + r.randint(6, 22), y + r.randint(4, 12)], fill=r.choice(roofs))
        _cache['town'] = t.filter(ImageFilter.GaussianBlur(1.0))
    off = (k * 6) % (W * 2)
    return _cache['town'].crop((off, 0, off + W, H))


def scene_still(k, rnd):
    """A still classroom (nothing moves)."""
    img = Image.new('RGB', (W, H), (228, 218, 194))
    d = ImageDraw.Draw(img)
    d.rectangle([700, 0, 1000, H], fill=(40, 96, 168))
    for x in range(60, W, 260):
        d.rectangle([x, 120, x + 190, 150], fill=(214, 172, 96))
    for x, col in [(240, (36, 36, 54)), (520, (90, 60, 40)), (880, (36, 36, 54))]:
        d.ellipse([x, -60, x + 120, 90], fill=col)
        d.polygon([(x - 20, H), (x + 10, 70), (x + 110, 70), (x + 140, H)], fill=(246, 246, 250))
    return img.filter(ImageFilter.GaussianBlur(0.8))


def scene_uniforms(k, rnd):
    """The report's green wall and uniforms; the girl on the left moves her arm and hair."""
    img = Image.new('RGB', (W, H), (122, 222, 124))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 120, W, H], fill=(252, 244, 206))
    d.arc([-300, 100, W + 300, 600], 180, 360, fill=(236, 150, 220), width=10)
    for x, hair in [(160, (150, 90, 60)), (430, (30, 30, 50)), (760, (230, 200, 130)), (1020, (50, 40, 50))]:
        d.ellipse([x, 20, x + 150, 170], fill=hair)
        d.polygon([(x - 30, H), (x + 10, 150), (x + 140, 150), (x + 180, H)], fill=(40, 110, 120))
    sway = int(40 * math.sin(k / 2.5))
    d.line([(300, 40), (520 + sway, 200)], fill=(150, 90, 60), width=14)
    d.ellipse([480 + sway, 150, 560 + sway, 210], fill=(247, 216, 194))
    return img.filter(ImageFilter.GaussianBlur(0.8))


def flash(base):
    """A white flash: the scene behind goes almost white for this frame (the subtitle stays on top)."""
    def f(k, rnd):
        img = base(k, rnd)
        return Image.blend(img, Image.new('RGB', (W, H), (250, 250, 250)), 0.85) if k in (100, 101) else img
    return f


def cut(a, b, at):
    def f(k, rnd):
        return (a if k < at else b)(k, rnd)
    return f


# ---------------------------------------------------------------- clips
# lines: (text, first frame, last frame, row, style)
CLIPS = [
    ('walk_long', scene_walk, 200, [('لماذا ملابسك وسخه جدا؟', 20, 175, 0, 'pink')]),
    ('hair_short', scene_hair, 120, [('ماذا ؟', 30, 41, 0, 'pink')]),
    ('hair_two', scene_hair, 200, [('رون لديها الكثير من الأصدقاء الذكون', 15, 95, 0, 'pink'),
                                   ('هل من الممكن أن تكون رون قد ضايقتها ...', 96, 185, 0, 'pink')]),
    ('car_akhi', scene_car, 220, [('أخي', 25, 200, 0, 'white')]),
    ('credits_abi', scene_credits, 200, [('أبي', 20, 170, 0, 'white')]),
    ('pan_town', scene_pan, 200, [('وقع سكاب بورست في فينيكس أريزونا', 10, 120, 0, 'white'),
                                  ('قبل ثماني ساعات.', 121, 190, 0, 'white')]),
    ('still_replace', scene_still, 200, [('معلمتنا لهذه السنه مهمله جدا ..', 20, 90, 0, 'pink'),
                                         ('معلمتنا لهذه السنه مهمله جدا', 91, 160, 0, 'pink')]),
    ('added_above', scene_uniforms, 200, [('ماذا ؟', 20, 90, 0, 'pink'), ('ايه ؟ أهاذا ؟', 70, 180, 1, 'pink')]),
    ('flash_walk', flash(scene_walk), 200, [('اه !عود السنجاب ذلك إنه لطيف', 30, 170, 0, 'pink')]),
    ('cut_behind', cut(scene_still, scene_hair, 90), 200, [('أأيقظك سقوطك القريب من خلال النافذه ؟', 30, 160, 0, 'pink')]),
    ('gap_two', scene_still, 160, [('نعم', 20, 60, 0, 'white'), ('نعم', 63, 110, 0, 'white')]),
    # two lines shown together, fading in and out over 6 frames (truth: the frames it is fully on)
    ('fade_two_lines', scene_hair, 200, [('هل أنت بخير؟', 30, 150, 1, 'white-fade'), ('نعم، أنا بخير', 30, 150, 0, 'white-fade')]),
    # a low-quality release: the walking scene at CRF 30
    ('walk_lowq', scene_walk, 200, [('لماذا ملابسك وسخه جدا؟', 20, 175, 0, 'pink')]),
]
CRF = {'walk_lowq': '30'}
FADE = 6

truth = []
for name, scene, frames, lines in CLIPS:
    rnd = random.Random(hash(name) & 0xffff)
    path = os.path.join(OUT, name + '.mp4')
    enc = subprocess.Popen(['ffmpeg', '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x{H}', '-r', FPS,
                            '-i', '-', '-c:v', 'libx264', '-preset', 'medium', '-crf', CRF.get(name, '20'), '-pix_fmt', 'yuv420p', path],
                           stdin=subprocess.PIPE)
    for k in range(frames):
        img = scene(k, rnd).convert('RGB')
        for text, a, b, row, style in lines:
            if style.endswith('-fade'):
                # fully on from a to b, fading over FADE frames on each side
                alpha = 1.0 if a <= k <= b else max(0.0, 1.0 - (a - k) / FADE) if k < a else max(0.0, 1.0 - (k - b) / FADE)
                if alpha > 0:
                    over = img.copy()
                    draw_line(over, text, row, style[:-5])
                    img = Image.blend(img, over, alpha)
            elif a <= k <= b:
                draw_line(img, text, row, style)
        enc.stdin.write(img.tobytes())
    enc.stdin.close()
    enc.wait()
    truth.append({'clip': name, 'frames': frames,
                  'lines': [{'text': t, 'first': a, 'last': b, 'row': r, 'box': line_box(t, r, st.replace('-fade', ''))} for t, a, b, r, st in lines]})
    print(name, frames, 'frames')

with open(os.path.join(OUT, 'truth.json'), 'w', encoding='utf-8') as f:
    json.dump(truth, f, ensure_ascii=False, indent=1)
