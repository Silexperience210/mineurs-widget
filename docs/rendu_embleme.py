#!/usr/bin/env python3
"""Rend les images de l'emblème animé du widget avec le MÊME lancer de rayons que le shader AGSL.

Le widget Android ne peut pas exécuter de shader (RemoteViews) : on pré-calcule N images d'un cycle
du « flow map » (période Tc = 7 s, donc boucle sans raccord) et le widget les enchaîne par ViewFlipper.

Usage : python3 docs/rendu_embleme.py <dossier res/drawable-nodpi> [largeur] [hauteur] [images]
"""
import sys
import numpy as np
from PIL import Image

TC = 7.0


def hachage(x, y):
    return np.modf(np.sin(x * 127.1 + y * 311.7) * 43758.5453)[0] % 1.0


def bruit(x, y):
    ix, iy = np.floor(x), np.floor(y)
    fx, fy = x - ix, y - iy
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = hachage(ix, iy), hachage(ix + 1, iy)
    c, d = hachage(ix, iy + 1), hachage(ix + 1, iy + 1)
    return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy


def fbm_orbite(x, y):
    v, a, fx, fy = 0.0, 0.5, 1.0, 1.0
    for i in range(4):
        v = v + a * bruit(x * fx + 1.7 * i, y * fy + 9.2)
        fx, fy, a = fx * 2.2, fy * 1.08, a * 0.5
    return v


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


def matiere(rr, phi):
    u0 = (np.modf(phi / 6.2831853 + 0.5 + 10)[0]) * 36.0
    w = smoothstep(32.0, 36.0, u0)
    f1 = fbm_orbite(u0, rr * 0.32)
    f2 = fbm_orbite(u0 - 36.0, rr * 0.32)
    g1 = bruit(u0 * 3.0, rr * 0.32)
    g2 = bruit((u0 - 36.0) * 3.0, rr * 0.32)
    fil = f1 + (f2 - f1) * w
    gr = g1 + (g2 - g1) * w
    return np.clip(0.55 + 1.1 * (fil - 0.47) + 0.18 * (gr - 0.5), 0.25, 1.4)


def corps_noir(x):
    x = np.clip(x, 0, 2)
    c = np.stack([np.ones_like(x), np.clip(0.18 + 0.62 * x, 0, 1), np.clip(-0.15 + 0.75 * x * x, 0, 1)], -1)
    s = smoothstep(1.25, 1.8, x)[..., None]
    return c + np.array([-0.12, 0.0, 0.14]) * s


def emission(q, vn, t, vitesse=1.0, eclat=1.0):
    rr = np.sqrt(q[..., 0] ** 2 + q[..., 2] ** 2)
    om = 0.7071 / (rr * np.sqrt(rr))
    fa = (t / TC) % 1.0
    fb = (t / TC + 0.5) % 1.0
    wa = 1 - abs(2 * fa - 1)
    ang = np.arctan2(q[..., 2], q[..., 0])
    dens = matiere(rr, ang - om * fb * TC * vitesse * 2.2 + 2.1) * (1 - wa) + \
        matiere(rr, ang - om * fa * TC * vitesse * 2.2) * wa
    x = 3.0 / rr
    T = x ** 0.75 * np.maximum(1 - np.sqrt(x), 0.0005) ** 0.25 / 0.488
    vo = np.sqrt(0.5 / np.maximum(rr - 1, 0.2))
    vdir = np.stack([-q[..., 2], np.zeros_like(rr), q[..., 0]], -1)
    vdir /= np.linalg.norm(vdir, axis=-1, keepdims=True)
    e = -vn / np.linalg.norm(vn, axis=-1, keepdims=True)
    gam = 1 / np.sqrt(np.maximum(1 - vo * vo, 0.05))
    g = np.sqrt(1 - 1 / rr) / (gam * (1 - vo * np.sum(vdir * e, -1)))
    I = T ** 2.2 * g ** 2.4 * dens * (0.35 + 0.85 * eclat) * 1.6
    bord = smoothstep(2.9, 3.25, rr) * (1 - smoothstep(10.0, 15.0, rr))
    alpha = bord * np.clip(0.45 + 0.45 * dens, 0, 0.95)
    return corps_noir(T * g) * I[..., None], alpha


def rendre(largeur, hauteur, t, el=0.13, K=0.95, cy=0.56):
    ys, xs = np.mgrid[0:hauteur, 0:largeur].astype(np.float64)
    uv_x = (xs + 0.5 - largeur / 2) / hauteur
    uv_y = -(ys + 0.5 - hauteur * cy) / hauteur
    D = 22.0
    cam = np.array([0.0, D * np.sin(el), -D * np.cos(el)])
    fwd = -cam / np.linalg.norm(cam)
    droite = np.cross([0.0, 1.0, 0.0], fwd); droite /= np.linalg.norm(droite)
    haut = np.cross(fwd, droite)
    v = fwd + (uv_x[..., None] * droite + uv_y[..., None] * haut) * K
    v /= np.linalg.norm(v, axis=-1, keepdims=True)
    p = np.broadcast_to(cam, v.shape).copy()
    h2 = np.sum(np.cross(p, v) ** 2, -1)
    b = np.sqrt(h2)

    col = np.zeros(v.shape)
    a = np.zeros(h2.shape)
    actif = np.ones(h2.shape, bool)
    n = np.zeros(h2.shape, int)
    for _ in range(150):
        r = np.linalg.norm(p, axis=-1)
        dt = np.where(r < 4, np.clip(0.03 * r * r, 0.01, 0.4), np.clip(0.07 * r, 0.2, 1.3))
        acc = -1.5 * h2[..., None] * p / (r ** 5)[..., None]
        vn = v + acc * dt[..., None]
        pn = p + vn * dt[..., None]
        croise = actif & (p[..., 1] * pn[..., 1] < 0) & (n < 3)
        if croise.any():
            tt = p[..., 1] / np.where(p[..., 1] - pn[..., 1] == 0, 1e-9, p[..., 1] - pn[..., 1])
            q = p + (pn - p) * tt[..., None]
            rr = np.sqrt(q[..., 0] ** 2 + q[..., 2] ** 2)
            ok = croise & (rr > 2.9) & (rr < 15)
            if ok.any():
                c, al = emission(q[ok], vn[ok], t)
                col[ok] += (1 - a[ok])[..., None] * c * al[..., None]
                a[ok] += (1 - a[ok]) * al
                n[ok] += 1
        p = np.where(actif[..., None], pn, p)
        v = np.where(actif[..., None], vn, v)
        actif &= (np.sum(p * p, -1) >= 1.0) & (a < 0.97)
        actif &= ~((np.sum(p * p, -1) > 2025) & (np.sum(p * v, -1) > 0))
        if not actif.any():
            break
    photon = np.exp(-((b - 2.615) / 0.045) ** 2)
    col += (1 - a)[..., None] * np.array([1.0, 0.86, 0.66]) * photon[..., None] * 0.9
    col = 1 - np.exp(-col * 1.6)
    # vignette circulaire : l'emblème se fond dans le fond du widget
    rv = np.sqrt((uv_x / (largeur / hauteur)) ** 2 * 4 + uv_y ** 2 * 4)
    alpha_img = 1 - smoothstep(0.82, 1.0, rv)
    rgb = np.clip(col * 255, 0, 255).astype(np.uint8)
    lum = np.clip(np.max(col, -1) * 1.6, 0, 1)
    al = (np.maximum(lum, 0.0) * alpha_img * 255).astype(np.uint8)
    return Image.fromarray(np.dstack([rgb, al]), "RGBA")


if __name__ == "__main__":
    dossier = sys.argv[1]
    largeur = int(sys.argv[2]) if len(sys.argv) > 2 else 288
    hauteur = int(sys.argv[3]) if len(sys.argv) > 3 else 144
    images = int(sys.argv[4]) if len(sys.argv) > 4 else 12
    for i in range(images):
        im = rendre(largeur, hauteur, TC * i / images)
        im.save(f"{dossier}/trou_noir_{i:02d}.png", optimize=True)
        print(f"image {i + 1}/{images}")
