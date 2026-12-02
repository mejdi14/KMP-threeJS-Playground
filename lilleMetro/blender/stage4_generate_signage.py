"""Stage 4 — Illustrated 2D Graphic Art & Signage Atlas Generator (Pillow + AI Poster Triptych).

Generates two crisp 2048x2048 textures in `lilleMetro/blender/work/textures/`:
1. `signage_atlas.png` — Ilévia M / M1 pylon, Quatre Cantons station nameplate,
   ESTAMINET / CAFÉ / BOULANGERIE / FRITERIE DU NORD shopfronts, enameled Lille
   street plaques, 3 vintage illustrated Lille posters, Art Deco Beffroi clock dial,
   and VAL 208 P87/VAL208 markings.
2. `street_markings.png` — Weathered French urban asphalt, zebra crosswalks,
   dashed corner centerlines, stop bars, and cobblestone texture.
3. `signage_uvs.json` — Exact Blender UV rects (u0, v0, u1, v1) for every graphic cell.

Run:
  python3 lilleMetro/blender/stage4_generate_signage.py [optional_poster_triptych_path]
"""

import json
import math
import os
import random
import sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TEX_DIR = os.path.join(os.path.dirname(__file__), "work", "textures")
os.makedirs(TEX_DIR, exist_ok=True)

ATLAS_W = 2048
ATLAS_H = 2048


def load_font(candidates, size):
    for p in candidates:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


FONT_SANS_BOLD = [
    "/System/Library/Fonts/Supplemental/Arial Black.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
    "/System/Library/Fonts/Supplemental/Futura.ttc",
    "/System/Library/Fonts/Helvetica.ttc",
]
FONT_SERIF_BOLD = [
    "/System/Library/Fonts/Supplemental/Georgia Bold.ttf",
    "/System/Library/Fonts/Supplemental/Baskerville.ttc",
    "/System/Library/Fonts/Supplemental/Didot.ttc",
]
FONT_CONDENSED = [
    "/System/Library/Fonts/Supplemental/Impact.ttf",
    "/System/Library/Fonts/Supplemental/Arial Narrow Bold.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
]


def add_subtle_patina(img, strength=14, seed=42):
    """Add warm painterly micro-grain so graphics look hand-painted, never sterile digital."""
    rng = random.Random(seed)
    w, h = img.size
    noise = Image.new("RGB", (w // 4, h // 4))
    px = noise.load()
    for y in range(h // 4):
        for x in range(w // 4):
            v = 128 + rng.randint(-strength, strength)
            px[x, y] = (v, v - 2, v - 5)
    noise = noise.resize((w, h), Image.BILINEAR)
    return Image.blend(img, noise, 0.12)


def draw_centered_text(draw, box, text, font, fill, stroke_width=0, stroke_fill=None):
    x0, y0, x1, y1 = box
    tb = draw.textbbox((0, 0), text, font=font, stroke_width=stroke_width)
    tw, th = tb[2] - tb[0], tb[3] - tb[1]
    tx = x0 + (x1 - x0 - tw) * 0.5 - tb[0]
    ty = y0 + (y1 - y0 - th) * 0.5 - tb[1]
    draw.text((tx, ty), text, font=font, fill=fill, stroke_width=stroke_width, stroke_fill=stroke_fill)


def px_to_uv(box):
    """Convert pixel rect (x0, y0, x1, y1) from top-left to Blender UV (u0, v0, u1, v1)."""
    x0, y0, x1, y1 = box
    return [x0 / ATLAS_W, 1.0 - (y1 / ATLAS_H), x1 / ATLAS_W, 1.0 - (y0 / ATLAS_H)]


def build_signage_atlas(poster_path=None):
    img = Image.new("RGB", (ATLAS_W, ATLAS_H), (235, 228, 214))
    draw = ImageDraw.Draw(img)
    uvs = {}

    # 1. Iconic Lille Métro M / M1 Pylon Sign (0, 0, 680, 1024)
    b_pylon = (0, 0, 680, 1024)
    draw.rectangle(b_pylon, fill=(244, 241, 234))
    # Subtle warm enamel border
    draw.rectangle((18, 18, 662, 1006), outline=(212, 206, 195), width=6)
    # Red rounded square M emblem (inspired by real Lille Métro red M square)
    draw.rounded_rectangle((74, 68, 606, 600), radius=46, fill=(214, 22, 32))
    draw.rounded_rectangle((96, 90, 584, 578), radius=34, outline=(248, 244, 238), width=12)
    f_m = load_font(FONT_SANS_BOLD, 390)
    draw_centered_text(draw, (80, 72, 600, 596), "M", f_m, (250, 247, 242))
    # Yellow Ilévia M1 pill badge below
    draw.rounded_rectangle((112, 664, 568, 920), radius=38, fill=(245, 196, 0), outline=(42, 38, 34), width=10)
    f_m1 = load_font(FONT_SANS_BOLD, 196)
    draw_centered_text(draw, (112, 664, 568, 920), "M1", f_m1, (28, 26, 24))
    uvs["pylon_m1"] = px_to_uv(b_pylon)

    # 2. Station Nameplate: QUATRE CANTONS · LILLE (680, 0, 2048, 280)
    b_st = (680, 0, 2048, 280)
    draw.rectangle(b_st, fill=(32, 39, 49))
    draw.rectangle((694, 14, 2034, 266), outline=(218, 212, 198), width=5)
    # Left red M icon + yellow M1 pill
    draw.rounded_rectangle((724, 52, 896, 228), radius=22, fill=(214, 22, 32))
    draw_centered_text(draw, (724, 52, 896, 228), "M", load_font(FONT_SANS_BOLD, 128), (250, 247, 242))
    draw.rounded_rectangle((922, 52, 1110, 228), radius=22, fill=(245, 196, 0))
    draw_centered_text(draw, (922, 52, 1110, 228), "M1", load_font(FONT_SANS_BOLD, 102), (28, 26, 24))
    # Station title
    draw_centered_text(draw, (1126, 36, 2016, 178), "QUATRE CANTONS", load_font(FONT_SANS_BOLD, 78), (248, 244, 236))
    draw_centered_text(draw, (1126, 172, 2016, 248), "MÉTRO DE LILLE · ILÉVIA", load_font(FONT_SERIF_BOLD, 40), (225, 192, 112))
    uvs["station_name"] = px_to_uv(b_st)

    # 3. ESTAMINET Shopfront Fascia (680, 280, 1680, 520)
    b_est = (680, 280, 1680, 520)
    draw.rectangle(b_est, fill=(78, 28, 24))
    draw.rectangle((698, 298, 1662, 502), outline=(224, 184, 108), width=7)
    draw.rectangle((710, 310, 1650, 490), outline=(165, 124, 66), width=2)
    draw_centered_text(draw, (710, 296, 1650, 474), "ESTAMINET", load_font(FONT_SERIF_BOLD, 118), (248, 236, 208),
                       stroke_width=2, stroke_fill=(44, 16, 14))
    draw_centered_text(draw, (710, 446, 1650, 496), "SPÉCIALITÉS DU NORD · BIÈRES", load_font(FONT_SERIF_BOLD, 28), (228, 188, 112))
    uvs["estaminet"] = px_to_uv(b_est)

    # 4. CAFÉ Corner Fascia (1680, 280, 2048, 520)
    b_cafe = (1680, 280, 2048, 520)
    draw.rectangle(b_cafe, fill=(68, 34, 24))
    draw.rectangle((1696, 298, 2032, 502), outline=(224, 184, 108), width=7)
    draw_centered_text(draw, (1696, 304, 2032, 496), "CAFÉ", load_font(FONT_SERIF_BOLD, 112), (248, 236, 208))
    uvs["cafe"] = px_to_uv(b_cafe)

    # 5. BOULANGERIE Shopfront Fascia (680, 520, 1680, 760)
    b_boul = (680, 520, 1680, 760)
    draw.rectangle(b_boul, fill=(52, 42, 34))
    draw.rectangle((698, 538, 1662, 742), outline=(232, 192, 106), width=7)
    draw_centered_text(draw, (710, 534, 1650, 708), "BOULANGERIE", load_font(FONT_SERIF_BOLD, 104), (250, 240, 214),
                       stroke_width=2, stroke_fill=(32, 24, 18))
    draw_centered_text(draw, (710, 686, 1650, 738), "PAINS TRADITION · PÂTISSERIE", load_font(FONT_SERIF_BOLD, 28), (232, 192, 106))
    uvs["boulangerie"] = px_to_uv(b_boul)

    # 6. FRITERIE DU NORD Kiosk Fascia (680, 760, 1680, 1024)
    b_frit = (680, 760, 1680, 1024)
    draw.rectangle(b_frit, fill=(238, 184, 24))
    draw.rectangle((696, 776, 1664, 1008), outline=(196, 32, 28), width=12)
    draw_centered_text(draw, (710, 774, 1650, 962), "FRITERIE", load_font(FONT_CONDENSED, 152), (188, 24, 22),
                       stroke_width=4, stroke_fill=(252, 244, 220))
    draw_centered_text(draw, (710, 948, 1650, 1002), "• FRITES FRAÎCHES DU NORD •", load_font(FONT_SANS_BOLD, 34), (44, 28, 22))
    uvs["friterie"] = px_to_uv(b_frit)

    # 7. French Enameled Street Plaques (1680, 520, 2048, 760) & (1680, 760, 2048, 1024)
    for key, box, line1, line2 in [
        ("plaque_1", (1680, 520, 2048, 760), "RUE DE", "BÉTHUNE"),
        ("plaque_2", (1680, 760, 2048, 1024), "PLACE DU", "BEFFROI"),
    ]:
        x0, y0, x1, y1 = box
        draw.rectangle(box, fill=(26, 62, 128))
        draw.rounded_rectangle((x0 + 18, y0 + 18, x1 - 18, y1 - 18), radius=24, outline=(242, 240, 234), width=8)
        draw_centered_text(draw, (x0 + 24, y0 + 36, x1 - 24, y0 + 124), line1, load_font(FONT_SANS_BOLD, 42), (245, 244, 240))
        draw_centered_text(draw, (x0 + 24, y0 + 114, x1 - 24, y1 - 32), line2, load_font(FONT_SANS_BOLD, 50), (248, 246, 240))
        uvs[key] = px_to_uv(box)

    # 8. Three Vintage Illustrated Lille Posters (0, 1024, 1440, 2048) -> 3 cells of 480x1024
    if poster_path and os.path.exists(poster_path):
        p_img = Image.open(poster_path).convert("RGB").resize((1440, 1024), Image.LANCZOS)
        img.paste(p_img, (0, 1024))
    else:
        # Clean stylized vector fallback if poster_path omitted
        colors = [((42, 92, 118), "LILLE", "BEFFROI"), ((148, 42, 34), "BIÈRE", "DU NORD"), ((212, 152, 48), "BRADERIE", "DE LILLE")]
        for i, (bg, t1, t2) in enumerate(colors):
            bx0 = i * 480
            draw.rectangle((bx0, 1024, bx0 + 480, 2048), fill=bg)
            draw.rectangle((bx0 + 22, 1046, bx0 + 458, 2026), outline=(244, 234, 210), width=10)
            draw_centered_text(draw, (bx0 + 30, 1100, bx0 + 450, 1340), t1, load_font(FONT_CONDENSED, 110), (248, 238, 214))
            draw_centered_text(draw, (bx0 + 30, 1740, bx0 + 450, 1980), t2, load_font(FONT_SERIF_BOLD, 74), (248, 224, 146))
    for i in range(3):
        uvs[f"poster_{i+1}"] = px_to_uv((i * 480 + 12, 1036, (i + 1) * 480 - 12, 2036))

    # 9. Art Deco Beffroi Golden Clock Dial (1440, 1024, 2048, 1632)
    b_clk = (1440, 1024, 2048, 1632)
    draw.rectangle(b_clk, fill=(224, 186, 98))
    cx, cy = 1440 + 304, 1024 + 304
    R = 278
    draw.ellipse((cx - R, cy - R, cx + R, cy + R), fill=(244, 226, 168), outline=(112, 78, 34), width=18)
    draw.ellipse((cx - R + 34, cy - R + 34, cx + R - 34, cy + R - 34), outline=(146, 104, 44), width=6)
    numerals = ["XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"]
    f_num = load_font(FONT_SERIF_BOLD, 46)
    for k, num in enumerate(numerals):
        ang = math.radians(k * 30 - 90)
        nx = cx + math.cos(ang) * (R - 74)
        ny = cy + math.sin(ang) * (R - 74)
        draw_centered_text(draw, (nx - 42, ny - 32, nx + 42, ny + 32), num, f_num, (46, 34, 22))
        # Minute tick
        tx0, ty0 = cx + math.cos(ang) * (R - 28), cy + math.sin(ang) * (R - 28)
        tx1, ty1 = cx + math.cos(ang) * (R - 10), cy + math.sin(ang) * (R - 10)
        draw.line((tx0, ty0, tx1, ty1), fill=(52, 38, 24), width=7)
    draw.ellipse((cx - 22, cy - 22, cx + 22, cy + 22), fill=(52, 38, 24))
    uvs["clock_dial"] = px_to_uv(b_clk)

    # 10. VAL 208 Windshield Decal (1440, 1632, 2048, 2048)
    b_val = (1440, 1632, 2048, 2048)
    draw.rectangle(b_val, fill=(22, 28, 36))
    draw.text((1480, 1666), "P87", font=load_font(FONT_SANS_BOLD, 88), fill=(242, 242, 238))
    draw.text((1480, 1924), "VAL 208", font=load_font(FONT_SANS_BOLD, 68), fill=(228, 232, 236))
    uvs["val208_front"] = px_to_uv(b_val)

    img = add_subtle_patina(img, strength=12, seed=17)
    out_atlas = os.path.join(TEX_DIR, "signage_atlas.png")
    img.save(out_atlas, "PNG")

    out_json = os.path.join(TEX_DIR, "signage_uvs.json")
    with open(out_json, "w") as f:
        json.dump(uvs, f, indent=2)
    print(f"Saved {out_atlas} and {out_json}")
    return out_atlas, uvs


def build_street_markings():
    """Generate 2048x2048 top-down French street asphalt + crosswalk markings for Plinth top.

    World bounds of Plinth_And_Street top surface:
      X in [-11.4, +12.8] (width = 24.2 m)
      Y in [-11.4, +11.4] (height = 22.8 m)
    """
    W, H = 2048, 2048
    X0, X1 = -11.4, 12.8
    Y0, Y1 = -11.4, 11.4

    def w2p(wx, wy):
        px = (wx - X0) / (X1 - X0) * W
        py = (1.0 - (wy - Y0) / (Y1 - Y0)) * H
        return px, py

    # Warm weathered French asphalt base
    img = Image.new("RGB", (W, H), (66, 68, 74))
    draw = ImageDraw.Draw(img)

    # Subtle radial street wear / tire track darker loop along the outer road (r ~ 8.6m)
    rng = random.Random(101)
    for _ in range(4500):
        rx = rng.randint(0, W - 1)
        ry = rng.randint(0, H - 1)
        r = rng.randint(4, 18)
        v = rng.randint(58, 78)
        draw.ellipse((rx - r, ry - r, rx + r, ry + r), fill=(v, v + 1, v + 4))

    # Subtle weathered yellow curb-edge no-parking line along inner sidewalk corner
    c_line = [w2p(-6.9, -6.9), w2p(5.2, -6.9), w2p(6.9, -5.2), w2p(6.9, 6.9)]
    draw.line(c_line, fill=(208, 174, 82), width=10)

    # White dashed centerlines along front-left (-Y road, Y=-8.4) and front-right (+X road)
    for dx in (-5.8, -4.2, -2.6, -1.0, 0.6):
        p0, p1 = w2p(dx, -8.55), w2p(dx + 0.95, -8.55)
        draw.line((p0, p1), fill=(228, 224, 214), width=12)

    # French Zebra Crosswalk #1 — West approach to front corner intersection (X in [1.9, 3.3], Y in [-10.6, -7.2])
    cw_white = (232, 228, 218)
    for i in range(6):
        wy0 = -10.35 + i * 0.56
        wy1 = wy0 + 0.30
        p0 = w2p(1.95, wy1)
        p1 = w2p(3.25, wy0)
        draw.rectangle((p0[0], p0[1], p1[0], p1[1]), fill=cw_white)

    # French Zebra Crosswalk #2 — East/North approach near V'Lille & Station (X in [4.5, 7.6], Y in [-7.6, -6.3])
    for i in range(5):
        wx0 = 4.65 + i * 0.56
        wx1 = wx0 + 0.30
        p0 = w2p(wx0, -6.25)
        p1 = w2p(wx1, -7.55)
        draw.rectangle((p0[0], p0[1], p1[0], p1[1]), fill=cw_white)

    # French Zebra Crosswalk #3 — Left street crossing near Friterie (X in [-7.6, -6.3], Y in [-5.8, -2.8])
    for i in range(5):
        wy0 = -5.6 + i * 0.56
        wy1 = wy0 + 0.30
        p0 = w2p(-7.6, wy1)
        p1 = w2p(-6.3, wy0)
        draw.rectangle((p0[0], p0[1], p1[0], p1[1]), fill=cw_white)

    # Subtle stop bars before crosswalks
    p0, p1 = w2p(1.55, -8.55), w2p(1.75, -10.45)
    draw.rectangle((p0[0], p0[1], p1[0], p1[1]), fill=(222, 218, 208))

    # Slightly soften & weather the painted road markings
    img = img.filter(ImageFilter.GaussianBlur(radius=0.8))
    img = add_subtle_patina(img, strength=16, seed=99)

    out_road = os.path.join(TEX_DIR, "street_markings.png")
    img.save(out_road, "PNG")
    print(f"Saved {out_road}")
    return out_road


if __name__ == "__main__":
    poster_arg = sys.argv[1] if len(sys.argv) > 1 else None
    build_signage_atlas(poster_arg)
    build_street_markings()
