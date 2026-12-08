#!/usr/bin/env python3
"""Rendu de la mise en page v2.0 (dégradés, barre de charge, halos, courbes remplies).
Ce n'est pas une capture d'écran : c'est le même dessin que le widget, composé en PIL pour
montrer le rendu avant installation."""
from PIL import Image, ImageDraw, ImageFont
import math, random

W, H = 800, 560
SS = 2  # suréchantillonnage pour l'anticrénelage
img = Image.new("RGB", (W * SS, H * SS), (6, 8, 11))
d = ImageDraw.Draw(img, "RGBA")


def police(taille, gras=False):
    chemins = [
        "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf" if gras
        else "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    ]
    for c in chemins:
        try:
            return ImageFont.truetype(c, taille * SS)
        except Exception:
            continue
    return ImageFont.load_default()


def degrade_vertical(box, haut, bas, rayon=0):
    x0, y0, x1, y1 = [int(v * SS) for v in box]
    calque = Image.new("RGB", (x1 - x0, y1 - y0))
    dd = ImageDraw.Draw(calque)
    for y in range(y1 - y0):
        t = y / max(1, (y1 - y0 - 1))
        dd.line([(0, y), (x1 - x0, y)], fill=tuple(
            int(haut[i] + (bas[i] - haut[i]) * t) for i in range(3)))
    masque = Image.new("L", calque.size, 0)
    ImageDraw.Draw(masque).rounded_rectangle([0, 0, calque.size[0] - 1, calque.size[1] - 1],
                                             radius=rayon * SS, fill=255)
    img.paste(calque, (x0, y0), masque)


def halo(cx, cy, r, couleur, alpha_max=170):
    for i in range(int(r * SS), 0, -1):
        t = i / (r * SS)
        a = int(alpha_max * (1 - t) ** 2)
        if a <= 1:
            continue
        d.ellipse([cx * SS - i, cy * SS - i, cx * SS + i, cy * SS + i],
                  fill=couleur + (a,))


# ── carte ──────────────────────────────────────────────────────────────
degrade_vertical((0, 0, W, H), (20, 26, 35), (6, 8, 11), rayon=26)
d.rounded_rectangle([1 * SS, 1 * SS, (W - 1) * SS, (H - 1) * SS], radius=25 * SS,
                    outline=(255, 106, 0, 60), width=SS)

# ── entête ─────────────────────────────────────────────────────────────
d.text((26 * SS, 22 * SS), "42,17", font=police(34, True), fill=(255, 106, 0))
d.text((132 * SS, 40 * SS), "TH/S", font=police(12), fill=(138, 151, 166))
d.text((W - 132 * SS, 26 * SS), "4/4 en ligne", font=police(12), fill=(200, 210, 220))
d.text((W - 132 * SS, 46 * SS), "il y a 2s · direct", font=police(11), fill=(92, 104, 117))

# ── barre de charge (débit réel / attendu) ─────────────────────────────
bx0, by0, bx1, by1 = 26, 84, W - 26, 92
d.rounded_rectangle([bx0 * SS, by0 * SS, bx1 * SS, by1 * SS], radius=4 * SS, fill=(255, 255, 255, 26))
part = 0.94
rempli = bx0 + (bx1 - bx0) * part
halo((bx0 + rempli) / 2, (by0 + by1) / 2, (rempli - bx0) / 2 + 8, (255, 106, 0), 90)
degrade_vertical((bx0, by0, rempli, by1), (255, 106, 0), (255, 178, 122), rayon=4)

# ── tuiles ─────────────────────────────────────────────────────────────
machines = [
    ("S19 PRO", 18.94, "1286 acc · 0 rej · Aucune °C", "3,14 G", True, "mine"),
    ("S19 88 TH", 12.61, "842 acc · 0 rej · 71 °C", "486 M", True, "mine"),
    ("NERDQAXE++", 5.22, "310 acc · 0 rej · 49 °C · 124 W", "238 M", True, "mine"),
    ("BITAXE BM1368", 3.40, "muet depuis 12 min", "336 M", False, "muet"),
]
x0, y0 = 26, 112
lw, lh, gout = (W - 52 - 16) / 2, 196, 16
for i, (nom, ths, meta, best, en_ligne, etat) in enumerate(machines):
    col, lig = i % 2, i // 2
    tx = x0 + col * (lw + gout)
    ty = y0 + lig * (lh + gout)
    degrade_vertical((tx, ty, tx + lw, ty + lh), (26, 32, 42), (10, 13, 18), rayon=15)
    d.rounded_rectangle([tx * SS, ty * SS, (tx + lw) * SS, (ty + lh) * SS], radius=14 * SS,
                        outline=(255, 255, 255, 20), width=SS)
    # voyant
    teinte = (34, 197, 94) if etat == "mine" else (245, 158, 11)
    halo(tx + 18, ty + 22, 11, teinte, 200)
    d.ellipse([(tx + 15) * SS, (ty + 19) * SS, (tx + 21) * SS, (ty + 25) * SS], fill=teinte)
    d.ellipse([(tx + 16) * SS, (ty + 20) * SS, (tx + 18) * SS, (ty + 22) * SS], fill=(255, 255, 255, 150))
    d.text(((tx + 30) * SS, (ty + 14) * SS), nom, font=police(11, True), fill=(200, 210, 220))

    couleur_ths = (231, 237, 243) if en_ligne else (110, 124, 137)
    d.text((tx + 14 * SS, (ty + 40) * SS), f"{ths:.2f}".replace(".", ","), font=police(28, True), fill=couleur_ths)
    d.text((tx + 14 * SS + 92 * SS, (ty + 60) * SS), "TH/s", font=police(10), fill=(92, 104, 117))

    # pastille best ≥ 1 G
    if best.endswith("G"):
        d.rounded_rectangle([(tx + lw - 74) * SS, (ty + 44) * SS, (tx + lw - 12) * SS, (ty + 64) * SS],
                            radius=6 * SS, fill=(255, 106, 0, 70), outline=(255, 106, 0, 160), width=SS)
        d.text(((tx + lw - 68) * SS, (ty + 48) * SS), "◆ " + best, font=police(11, True), fill=(255, 150, 60))
    else:
        d.text(((tx + lw - 74) * SS, (ty + 48) * SS), "◆ " + best, font=police(11), fill=(138, 151, 166))

    couleur_meta = (245, 158, 11) if etat == "muet" else (138, 151, 166)
    d.text((tx + 14 * SS, (ty + 82) * SS), meta, font=police(10), fill=couleur_meta)

    # courbe remplie + halo en tête
    random.seed(i + 7)
    cy0, cy1 = ty + 106, ty + lh - 14
    valeurs, v = [], ths
    for _ in range(34):
        v = max(0.4, v + random.uniform(-0.09, 0.10) * ths)
        valeurs.append(v)
    mini, maxi = min(valeurs), max(valeurs)
    etendue = maxi - mini if maxi - mini > 0.05 else 1
    pts = []
    for k, val in enumerate(valeurs):
        px = tx + 14 + k * (lw - 40) / (len(valeurs) - 1)
        py = cy1 - (val - mini) / etendue * (cy1 - cy0)
        pts.append((px, py))
    accent = (255, 106, 0) if en_ligne else (120, 130, 140)
    for k in range(len(pts) - 1):
        t = k / (len(pts) - 1)
        d.line([pts[k][0] * SS, pts[k][1] * SS, pts[k + 1][0] * SS, pts[k + 1][1] * SS],
               fill=accent + (int(70 + 110 * t),), width=int(2.4 * SS))
    for k in range(1, len(pts)):
        d.polygon([pts[k - 1][0] * SS, cy1 * SS, pts[k][0] * SS, cy1 * SS,
                   pts[k][0] * SS, pts[k][1] * SS, pts[k - 1][0] * SS, pts[k - 1][1] * SS],
                  fill=accent + (14,))
    hx, hy = pts[-1]
    halo(hx, hy, 12, accent, 190)
    d.ellipse([(hx - 2.6) * SS, (hy - 2.6) * SS, (hx + 2.6) * SS, (hy + 2.6) * SS],
              fill=(255, 178, 122) if en_ligne else (150, 160, 170))

# ── pied ───────────────────────────────────────────────────────────────
d.text((26 * SS, (H - 30) * SS), "◆ best session 3,14 G · 304 W", font=police(10), fill=(92, 104, 117))
d.text(((W - 60) * SS, (H - 36) * SS), "↻", font=police(16), fill=(255, 106, 0))

img = img.resize((W, H), Image.Resampling.LANCZOS)
img.save("/home/silex/chantiers/widget-mineurs/docs/apercu-v2.jpg", quality=93)
print("aperçu écrit :", img.size)
