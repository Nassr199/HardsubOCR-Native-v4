#!/usr/bin/env python3
"""3.0.13: anime fansub-style subtitle areas, drawn from scratch (nothing copyrighted).

Arabic letters with a thick dark outline (white, or the light pink of the reports' anime hard sub) straight
on a flat, bright cartoon scene, in a 1230x216 area
(VideoSubFinder's crop of a 1280x720 frame) — the cases of the community's first reports: short lines Lens
missed («وجدته», «حقا»), a «!» glued to the next word (read as «ا»), «؟» set apart from its word, a
translator's typo (does Lens «correct» it?), a short name (the closer look), and areas with no subtitle at
all (no phantom letters may come out).

Since 3.0.13 also the report's town frame (a teal name in a two-line cream subtitle) and its shaded calligraphic
«وجدته» style.

Usage: make_frames_anime.py bench/images — writes the new pictures and adds them to truth.json (the other
pictures are not drawn again: make_frames.py adds unseeded noise).
"""
import json, os, random, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont, features

assert features.check('raqm'), "needs libraqm for Arabic shaping"
OUT = sys.argv[1]
AW, AH = 1230, 216
FONT = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 46)


def scene(kind, seed):
    rnd = random.Random(seed)
    if kind == 'hand':  # green wall, a light hand holding a cutter (grey blade, red handle), a paper
        img = Image.new('RGB', (AW, AH), (150, 202, 152))
        d = ImageDraw.Draw(img)
        d.rectangle([980, 0, AW, AH], fill=(244, 244, 248))
        for y in range(14, AH, 17):
            d.line([(1000, y), (1205, y)], fill=(176, 176, 196), width=4)
        d.polygon([(450, AH), (540, 30), (770, 10), (930, AH)], fill=(247, 216, 194))
        d.line([(540, 30), (450, AH)], fill=(120, 80, 70), width=3)
        d.polygon([(598, 0), (652, 0), (705, AH), (642, AH)], fill=(160, 160, 170))
        d.line([(588, 0), (636, AH)], fill=(176, 22, 52), width=15)
        d.line([(662, 0), (716, AH)], fill=(176, 22, 52), width=15)
        for y in range(10, AH, 26):
            d.line([(610, y), (650, y + 6)], fill=(120, 120, 130), width=2)
        return img.filter(ImageFilter.GaussianBlur(0.8))
    if kind == 'bento':  # pink cloth with small flowers, an orange bowl, rice, a tomato, broccoli
        img = Image.new('RGB', (AW, AH), (242, 224, 228))
        d = ImageDraw.Draw(img)
        for _ in range(26):
            x, y = rnd.randint(0, AW), rnd.randint(0, AH)
            for dx, dy, col in [(0, 0, (214, 70, 90)), (9, 4, (90, 120, 200)), (-8, 5, (120, 170, 90))]:
                d.ellipse([x + dx, y + dy, x + dx + 8, y + dy + 8], fill=col)
        d.ellipse([170, 40, 1110, 470], fill=(226, 96, 46))
        d.ellipse([200, 60, 1080, 450], fill=(250, 250, 246))
        d.ellipse([310, 70, 470, 220], fill=(214, 24, 30))
        d.ellipse([760, 60, 980, 260], fill=(52, 140, 60))
        d.ellipse([500, 90, 700, 260], fill=(250, 214, 80))
        return img.filter(ImageFilter.GaussianBlur(0.8))
    if kind == 'classroom':  # beige wall, blue doors, desks, dark hair and white shirts
        img = Image.new('RGB', (AW, AH), (228, 218, 194))
        d = ImageDraw.Draw(img)
        d.rectangle([700, 0, 1000, AH], fill=(40, 96, 168))
        for x in range(60, AW, 260):
            d.rectangle([x, 120, x + 190, 150], fill=(214, 172, 96))
            d.rectangle([x + 10, 150, x + 20, AH], fill=(120, 120, 130))
        for x, col in [(240, (36, 36, 54)), (520, (90, 60, 40)), (880, (36, 36, 54)), (1100, (220, 190, 120))]:
            d.ellipse([x, -60, x + 120, 90], fill=col)
            d.polygon([(x - 20, AH), (x + 10, 70), (x + 110, 70), (x + 140, AH)], fill=(246, 246, 250))
        return img.filter(ImageFilter.GaussianBlur(0.8))
    if kind == 'city':  # a busy aerial town: small roofs of every colour, trees, roads (the report's frame)
        img = Image.new('RGB', (AW, AH), (150, 140, 132))
        d = ImageDraw.Draw(img)
        roofs = [(190, 176, 170), (120, 100, 96), (200, 160, 150), (96, 112, 90), (170, 170, 176), (140, 92, 80),
                 (210, 196, 180), (80, 96, 70), (160, 130, 140), (230, 220, 214)]
        for _ in range(1400):
            x, y = rnd.randint(-10, AW), rnd.randint(-6, AH)
            d.rectangle([x, y, x + rnd.randint(6, 22), y + rnd.randint(4, 12)], fill=rnd.choice(roofs))
        for _ in range(60):
            x, y = rnd.randint(0, AW), rnd.randint(0, AH)
            d.ellipse([x, y, x + rnd.randint(8, 18), y + rnd.randint(8, 18)], fill=(52, 84, 48))
        for x in range(-200, AW, 170):
            d.line([(x, AH), (x + 260, 0)], fill=(186, 180, 172), width=3)
        return img.filter(ImageFilter.GaussianBlur(1.1))
    if kind == 'bag':  # a cream wall, a purple school bag and long dark hair falling by the subtitle's start
        img = Image.new('RGB', (AW, AH), (246, 238, 206))
        d = ImageDraw.Draw(img)
        d.rectangle([700, 20, 1010, AH], fill=(150, 90, 190), outline=(40, 20, 50), width=4)
        d.line([(760, 20), (760, AH)], fill=(230, 200, 240), width=10)
        # the hair's strands start right where the subtitle's first word ends (its right side)
        x0 = BAG_EDGE + 3
        for k, x in enumerate(range(x0, x0 + 150, 24)):
            d.line([(x, 0), (x + (8 if k % 2 else -6), AH)], fill=(28, 26, 40), width=6 + k % 3 * 3)
        d.polygon([(x0 + 160, 0), (1230, 0), (1230, AH), (x0 + 190, AH)], fill=(40, 38, 60))
        for x in range(120, 640, 120):
            d.rectangle([x, 0, x + 70, AH], fill=(36, 36, 48))
            d.line([(x + 35, 0), (x + 35, AH)], fill=(70, 70, 90), width=2)
        return img.filter(ImageFilter.GaussianBlur(0.8))
    if kind == 'shoes':  # a wooden floor, legs walking, black shoes with a white shine by the subtitle's end
        img = Image.new('RGB', (AW, AH), (150, 92, 112))
        d = ImageDraw.Draw(img)
        for x in range(-100, AW, 70):
            d.line([(x, 0), (x + 120, AH)], fill=(120, 70, 92), width=3)
        for x in (300, 420):
            d.rectangle([x, 0, x + 50, 140], fill=(20, 20, 26))
        d.rectangle([560, 0, 610, 150], fill=(246, 244, 240))
        d.rectangle([980, 0, 1180, AH], fill=(60, 30, 70))
        # a black shoe just above the line's left end, with a small white shine on it
        x0 = SHOE_X
        d.ellipse([x0 - 40, 112, x0 + 46, 160], fill=(16, 14, 18))
        d.line([(x0, 136), (x0 + 3, 148)], fill=(250, 250, 250), width=4)
        return img.filter(ImageFilter.GaussianBlur(0.8))
    if kind == 'stripes':  # pale blue with cream stripes, a brown head and shoulders at the left
        img = Image.new('RGB', (AW, AH), (130, 140, 220))
        d = ImageDraw.Draw(img)
        for y in range(10, AH, 30):
            d.rectangle([0, y, AW, y + 12], fill=(250, 240, 170))
        d.ellipse([-80, -200, 420, 200], fill=(140, 84, 70))
        d.polygon([(0, 150), (380, 150), (420, AH), (0, AH)], fill=(36, 120, 120))
        return img.filter(ImageFilter.GaussianBlur(0.8))
    # 'green': a flat bright green wall, a cream floor with a pink line, uniforms
    img = Image.new('RGB', (AW, AH), (122, 222, 124))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 120, AW, AH], fill=(252, 244, 206))
    d.arc([-300, 100, AW + 300, 600], 180, 360, fill=(236, 150, 220), width=10)
    for x, hair in [(160, (150, 90, 60)), (430, (30, 30, 50)), (760, (230, 200, 130)), (1020, (50, 40, 50))]:
        d.ellipse([x, 20, x + 150, 170], fill=hair)
        d.polygon([(x - 30, AH), (x + 10, 150), (x + 140, 150), (x + 180, AH)], fill=(40, 110, 120))
    return img.filter(ImageFilter.GaussianBlur(0.8))


WHITE = ((255, 255, 255), (0, 0, 0))
# the hard sub of the reports' anime frames (measured on them): light pink letters, a very dark brown outline
PINK = ((226, 202, 197), (35, 18, 13))


def subtitle(img, line, colours=WHITE):
    """Letters with a 4 px outline, centred low in the area, no box (anime fansub style)."""
    if not line:
        return [0, 0, 0, 0]
    d = ImageDraw.Draw(img)
    xy = (AW // 2, AH - 50)
    d.text(xy, line, font=FONT, fill=colours[0], anchor='mm', direction='rtl', language='ar',
           stroke_width=4, stroke_fill=colours[1])
    return list(d.textbbox(xy, line, font=FONT, anchor='mm', direction='rtl', language='ar', stroke_width=4))


CREAM = ((246, 244, 236), (34, 34, 30))
# the report's coloured name: a teal fill with a darker teal outline (measured: fill ≈ (5, 140, 155), outline ≈ (0, 73, 92))
TEAL = ((5, 140, 155), (0, 64, 80))
SMALL = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 34)


def words_line(img, words, y, font=SMALL, stroke=3):
    """One line drawn word by word from the right (a colour per word, as fansubs colour names)."""
    d = ImageDraw.Draw(img)
    space = d.textlength(' ', font=font)
    widths = [d.textlength(t, font=font, direction='rtl', language='ar') for t, _ in words]
    x = AW / 2 + (sum(widths) + space * (len(words) - 1)) / 2
    boxes = []
    for (t, colours), wd in zip(words, widths):
        d.text((x, y), t, font=font, fill=colours[0], anchor='rs', direction='rtl', language='ar',
               stroke_width=stroke, stroke_fill=colours[1])
        boxes.append(d.textbbox((x, y), t, font=font, anchor='rs', direction='rtl', language='ar', stroke_width=stroke))
        x -= wd + space
    return [min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes)]


SERIF = ImageFont.truetype('/usr/share/fonts/truetype/freefont/FreeSerifBold.ttf', 60)


SERIF_LINE = ImageFont.truetype('/usr/share/fonts/truetype/freefont/FreeSerifBold.ttf', 50)


def shaded(img, line, top=(252, 244, 244), bottom=(150, 128, 128), font=None):
    """The style of the report's «وجدته»: a calligraphic face, a fill that darkens downwards, a thick black
    outline and a black drop shadow to the lower right."""
    xy = (AW // 2, AH - 52)
    kw = dict(font=font or SERIF, anchor='mm', direction='rtl', language='ar')
    shadow = Image.new('L', (AW, AH), 0)
    ImageDraw.Draw(shadow).text((xy[0] + 5, xy[1] + 6), line, fill=255, stroke_width=5, stroke_fill=255, **kw)
    img.paste((0, 0, 0), (0, 0), shadow.filter(ImageFilter.GaussianBlur(1.2)))
    outline = Image.new('L', (AW, AH), 0)
    ImageDraw.Draw(outline).text(xy, line, fill=255, stroke_width=5, stroke_fill=255, **kw)
    img.paste((8, 6, 6), (0, 0), outline)
    fill = Image.new('L', (AW, AH), 0)
    ImageDraw.Draw(fill).text(xy, line, fill=255, **kw)
    box = fill.getbbox() or (0, 0, AW, AH)
    grad = Image.new('RGB', (AW, AH))
    gd = ImageDraw.Draw(grad)
    for yy in range(AH):
        t = min(1.0, max(0.0, (yy - box[1]) / max(1, box[3] - box[1])))
        gd.line([(0, yy), (AW, yy)], fill=tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    img.paste(grad, (0, 0), fill)
    return list(ImageDraw.Draw(img).textbbox(xy, line, stroke_width=5, **kw))


CASES = [
    ('32_anime_found_hand', 'وجدته', 'hand', 600, WHITE, 'a short white line on a light hand (Lens missed it)'),
    ('33_anime_really_hand', 'حقا', 'hand', 601, WHITE, 'a three-letter white line on a light hand (Lens missed it)'),
    ('34_anime_really_q_green', 'حقًا؟', 'green', 602, PINK, 'a short pink question on a flat green wall'),
    ('35_anime_excl_glued_bento', 'اه !عود السنجاب ذلك إنه لطيف', 'bento', 603, PINK, 'pink, «!» glued to the next word (read as «ا»?)'),
    ('36_anime_q_apart_green', 'ايه ؟ أهاذا ؟', 'green', 604, PINK, 'pink, «؟» set apart from its word'),
    ('37_anime_typo_classroom', 'بصراحه ، بجب عليكي أن تكوني أكثر حذرا', 'classroom', 605, PINK, "pink, the translator's typo «بجب» (kept as written?)"),
    ('38_anime_name_classroom', 'سامي!', 'classroom', 606, PINK, 'a short pink name — no common word: the closer look decides'),
    ('39_anime_none_bento', '', 'bento', 607, WHITE, 'no subtitle at all (flowers, food): no letters may come out'),
    ('40_anime_none_hand', '', 'hand', 608, WHITE, 'no subtitle at all (hand, cutter, paper): no letters may come out'),
    # the report's two-line subtitle: a teal name in a cream line (Lens read «سكاب» as «صحاب»), quotes, «٨», a period
    ('41_anime_teal_name_city', 'وقع سكاب بورست في\n”فينيكس-أريزونا“ قبل ٨ ساعات.', 'city', 609,
     [[('وقع', CREAM), ('سكاب', TEAL), ('بورست', TEAL), ('في', CREAM)],
      [('”فينيكس-أريزونا“', CREAM), ('قبل', CREAM), ('٨', CREAM), ('ساعات.', CREAM)]],
     'two lines, a teal name in a cream line on a busy town, quotes and «٨» (Lens: «صحاب»? quotes moved?)'),
    # the report's own style of «وجدته»: a calligraphic face shaded downwards, a thick outline, a drop shadow
    ('42_anime_found_shaded_hand', 'وجدته', 'hand', 610, 'shaded', 'the report\'s «وجدته» style: calligraphic, shaded fill, drop shadow'),
    ('43_anime_really_shaded_hand', 'حقا', 'hand', 611, 'shaded', 'three letters in the shaded calligraphic style'),
    # 3.0.14: the reports' own lines, in the pink shaded style — what Lens got wrong on them
    ('44_anime_roon_hair_bag', 'رون لديها الكثير من الأصدقاء الذكون', 'bag', 612, 'pink',
     'pink shaded, dark hair strokes by the first word (Lens: «ارون»?)'),
    ('45_anime_double_hamza_classroom', 'أأيقظك سقوطك القريب من خلال النافذه ؟', 'classroom', 613, 'pink',
     'pink shaded over desks, «أأيقظك» (Lens: «ا أيقظك»?)'),
    ('46_anime_excl_shaded_bento', 'اه !عود السنجاب ذلك إنه لطيف', 'bento', 614, 'pink',
     'pink shaded, «!» glued to the next word (Lens: «اعود»?)'),
    ('47_anime_ahatha_shaded_green', 'ايه ؟ أهاذا ؟', 'green', 615, 'pink',
     'pink shaded, «أهاذا» (Lens: «ألماذا»?)'),
    # 3.0.15: the second report — a short line Lens ignored, and the dots and marks the letters alone lost
    ('48_anime_matha_short_green', 'ماذا ؟', 'green', 616, 'pink',
     'pink shaded, a short «ماذا ؟» low over uniforms (Lens ignored it?)'),
    ('49_anime_dots2_stripes', 'معلمتنا لهذه السنه مهمله جدا ..', 'stripes', 617, 'pink',
     'pink shaded, two dots at the end (the letters alone dropped them?)'),
    ('50_anime_dots3_classroom', 'هل من الممكن أن تكون رون قد ضايقتها ...', 'classroom', 618, 'pink',
     'pink shaded, three dots at the end (the letters alone dropped them?)'),
    ('51_anime_shine_q_shoes', 'لماذا ملابسك وسخه جدا؟', 'shoes', 619, 'pink',
     'pink shaded, a shoe\'s white shine above «جدا؟» (Lens: «جدان»?)'),
]

path = os.path.join(OUT, 'truth.json')
truth = json.load(open(path, encoding='utf-8'))
names = {c[0] + '.jpg' for c in CASES}
truth = [t for t in truth if t['file'] not in names]
BAG_EDGE = 1060
SHOE_X = 400
for name, line, kind, seed, colours, note in CASES:
    if kind in ('bag', 'shoes'):
        probe = ImageDraw.Draw(Image.new('RGB', (AW, AH)))
        tb = probe.textbbox((AW // 2, AH - 52), line, font=SERIF_LINE, anchor='mm', direction='rtl', language='ar', stroke_width=5)
        BAG_EDGE = tb[2]
        # the shine sits just above the line's left end (its last word)
        SHOE_X = tb[0] + 34
    img = scene(kind, seed)
    if colours == 'shaded':
        box = shaded(img, line)
    elif colours == 'pink':
        box = shaded(img, line, top=(240, 216, 212), bottom=(198, 166, 160), font=SERIF_LINE)
    elif isinstance(colours, list):  # lines of (word, colours), from the bottom line up
        boxes = [words_line(img, words, AH - 34 - 50 * (len(colours) - 1 - i)) for i, words in enumerate(colours)]
        box = [min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes)]
    else:
        box = subtitle(img, line, colours)
    img.save(os.path.join(OUT, name + '.jpg'), quality=95)
    truth.append({'file': name + '.jpg', 'truth': line, 'note': 'anime style 1230×216, ' + note, 'box': [0, 0, 0, 0], 'text': box})
with open(path, 'w', encoding='utf-8') as f:
    json.dump(truth, f, ensure_ascii=False, indent=1)
print(len(CASES), 'anime pictures,', len(truth), 'in truth.json')
