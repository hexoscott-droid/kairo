#!/usr/bin/env python3
"""
Gera o icone oficial do KAIRO (Android Adaptive Icon + icone legado + monocromatico).

Conceito: nucleo de IA com um olho digital luminoso no centro.
Paleta: azul-marinho profundo, azul eletrico, ciano luminoso.

Geometria (base de 108 dp = 432 px a xxxhdpi):
  - Background: gradiente azul-marinho com brilho eletrico suave (camada completa, sem zonas).
  - Foreground: olho + anel HUD. Tudo dentro do circulo de seguranca de 66 dp (raio 132 px).

Uso (requer Pillow):
  python3 tools/generate_icon.py            # escreve em app/src/main/res e branding/
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RES = os.path.join(ROOT, "app", "src", "main", "res")
BRANDING = os.path.join(ROOT, "branding")

BASE = 432      # 108 dp @ xxxhdpi
SS = 4          # supersampling para bordas suaves
W = BASE * SS

NAVY_TOP = (10, 30, 74)
NAVY_BOT = (2, 8, 24)
ELECTRIC = (31, 107, 255)
CYAN = (52, 232, 255)
GLOW = (70, 226, 255)
CORE = (214, 252, 255)
DEEP = (3, 10, 30)

# Densidades Android: adaptive (108 dp) e legado (48 dp)
DENSITIES = {
    "mdpi": (108, 48),
    "hdpi": (162, 72),
    "xhdpi": (216, 96),
    "xxhdpi": (324, 144),
    "xxxhdpi": (432, 192),
}


def S(v):
    return int(round(v * SS))


def box(cx, cy, r):
    return [S(cx - r), S(cy - r), S(cx + r), S(cy + r)]


def mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def almond(cx, cy, hw, hh, n=90):
    """Contorno de olho: dois arcos quadraticos de L a R, com vertices em (cx, cy -/+ hh)."""
    L, R = (cx - hw, cy), (cx + hw, cy)
    ct, cb = (cx, cy - 2 * hh), (cx, cy + 2 * hh)

    def q(p0, p1, p2, t):
        return ((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
                (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1])

    top = [q(L, ct, R, i / n) for i in range(n + 1)]
    bot = [q(R, cb, L, i / n) for i in range(n + 1)]
    pts = top + bot[1:-1]
    return [(S(x), S(y)) for x, y in pts]


def background():
    img = Image.new("RGBA", (W, W))
    d = ImageDraw.Draw(img)
    for y in range(W):
        d.line([(0, y), (W, y)], fill=mix(NAVY_TOP, NAVY_BOT, y / (W - 1)) + (255,))
    glow = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse(box(216, 196, 230), fill=ELECTRIC + (110,))
    glow = glow.filter(ImageFilter.GaussianBlur(S(90)))
    img.alpha_composite(glow)
    return img


def foreground(mono=False):
    sharp = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sharp)
    glow = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)

    ring_r = 126
    ring_w = S(2.5)
    pts = almond(216, 216, 98, 60)

    if mono:
        white = (255, 255, 255, 255)
        for k in range(4):
            sd.arc(box(216, 216, ring_r), 90 * k + 17, 90 * k + 73, fill=white, width=ring_w)
            a = math.radians(90 * k + 45)
            x, y = 216 + ring_r * math.cos(a), 216 + ring_r * math.sin(a)
            sd.ellipse(box(x, y, 3), fill=white)
        sd.line(pts + [pts[0]], fill=white, width=S(4.5), joint="curve")
        sd.ellipse(box(216, 216, 50), fill=white)
        sd.ellipse(box(216, 216, 22), fill=(0, 0, 0, 0))
        sd.ellipse(box(216, 216, 8), fill=white)
        return sharp

    ring_col = CYAN + (170,)
    for k in range(4):
        sd.arc(box(216, 216, ring_r), 90 * k + 17, 90 * k + 73, fill=ring_col, width=ring_w)
        gd.arc(box(216, 216, ring_r), 90 * k + 17, 90 * k + 73, fill=GLOW + (255,), width=ring_w)
        a = math.radians(90 * k + 45)
        x, y = 216 + ring_r * math.cos(a), 216 + ring_r * math.sin(a)
        sd.ellipse(box(x, y, 3), fill=CYAN + (235,))

    sd.polygon(pts, fill=(4, 14, 40, 235))
    sd.line(pts + [pts[0]], fill=CYAN + (255,), width=S(4.5), joint="curve")
    gd.line(pts + [pts[0]], fill=GLOW + (255,), width=S(4.5), joint="curve")

    # iris: gradiente radial azul eletrico (exterior) -> ciano (interior)
    for r in range(50, 19, -1):
        t = (50 - r) / 30
        sd.ellipse(box(216, 216, r), fill=mix(ELECTRIC, CYAN, t) + (255,))
    gd.ellipse(box(216, 216, 50), outline=GLOW + (255,), width=S(2))

    sd.ellipse(box(216, 216, 22), fill=DEEP + (255,))
    sd.ellipse(box(216, 216, 8), fill=CORE + (255,))
    gd.ellipse(box(216, 216, 8), fill=CORE + (255,))

    glow = glow.filter(ImageFilter.GaussianBlur(S(9)))
    out = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    out.alpha_composite(glow)
    out.alpha_composite(glow)
    out.alpha_composite(sharp)
    return out


def composite_full():
    img = background()
    img.alpha_composite(foreground())
    return img


def rounded_mask(size, radius_frac, circle=False):
    big = size * 4
    m = Image.new("L", (big, big), 0)
    d = ImageDraw.Draw(m)
    if circle:
        d.ellipse([0, 0, big - 1, big - 1], fill=255)
    else:
        d.rounded_rectangle([0, 0, big - 1, big - 1], radius=big * radius_frac, fill=255)
    return m.resize((size, size), Image.LANCZOS)


def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, "PNG", optimize=True)


def main():
    bg = background()
    fg = foreground()
    mono = foreground(mono=True)
    full = Image.alpha_composite(bg.copy(), fg)

    for dens, (adp, leg) in DENSITIES.items():
        d = os.path.join(RES, f"mipmap-{dens}")
        save(bg.convert("RGB").resize((adp, adp), Image.LANCZOS), os.path.join(d, "ic_launcher_background.png"))
        save(fg.resize((adp, adp), Image.LANCZOS), os.path.join(d, "ic_launcher_foreground.png"))
        save(mono.resize((adp, adp), Image.LANCZOS), os.path.join(d, "ic_launcher_monochrome.png"))

        legacy = full.resize((leg, leg), Image.LANCZOS)
        sq = Image.new("RGBA", (leg, leg), (0, 0, 0, 0))
        sq.paste(legacy, (0, 0), rounded_mask(leg, 0.22))
        save(sq, os.path.join(d, "ic_launcher.png"))
        rd = Image.new("RGBA", (leg, leg), (0, 0, 0, 0))
        rd.paste(legacy, (0, 0), rounded_mask(leg, 0, circle=True))
        save(rd, os.path.join(d, "ic_launcher_round.png"))

    save(full.convert("RGB").resize((1024, 1024), Image.LANCZOS), os.path.join(BRANDING, "kairo_icon_1024.png"))
    print("icone gerado em", RES, "e", BRANDING)


if __name__ == "__main__":
    sys.exit(main())
