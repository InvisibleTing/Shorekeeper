# Limpia la capa de mariposas (fondo_vuelo): deja solo la silueta de cada mariposa, sin los pedazos de alas
# grandes, telas o niebla que quedaban alrededor y que al aletear parecían flores. Lo que se quita se
# devuelve a fondo_capa, así la imagen quieta sigue igual. La mariposa pegada al ala grande (492, 240)
# vuelve entera a la capa: ya no vuela.
# Uso: python3 mariposas.py <carpeta drawable-nodpi> <carpeta de salida>
import sys, numpy as np, cv2
from PIL import Image
src, dst = sys.argv[1], sys.argv[2]
capa = np.array(Image.open(src + '/fondo_capa.webp').convert('RGB')).astype(np.float32)
fly = np.array(Image.open(src + '/fondo_vuelo.webp').convert('RGB')).astype(np.float32)
H, W = fly.shape[:2]
# x, y, radio (los mismos del sombreador); None = se queda quieta en la capa
B = [(588, 410, 84), (699, 622, 82), (492, 240, None), (256, 216, 46), (178, 886, 58), (711, 927, 34), (36, 478, 34)]
keep = np.zeros((H, W), np.float32)
lum = fly @ np.array([.3, .55, .15], np.float32)
for x, y, r in B:
    if r is None: continue
    roi = np.zeros((H, W), np.uint8); cv2.circle(roi, (x, y), int(r * 1.05), 1, -1)
    m = ((lum > 28) & (roi > 0)).astype(np.uint8)
    m = cv2.morphologyEx(m, cv2.MORPH_CLOSE, np.ones((3, 3), np.uint8))
    n, l, st, cen = cv2.connectedComponentsWithStats(m)
    if n <= 1: continue
    # la pieza grande más cercana al centro es la mariposa
    best = max(range(1, n), key=lambda i: st[i, 4] / (1 + 0.02 * np.hypot(cen[i][0] - x, cen[i][1] - y)))
    sil = (l == best).astype(np.uint8)
    sil = cv2.dilate(sil, np.ones((7, 7), np.uint8))
    keep = np.maximum(keep, cv2.GaussianBlur(sil.astype(np.float32), (0, 0), 1.6))
new_fly = fly * keep[..., None]
new_capa = np.clip(capa + fly - new_fly, 0, 255)
Image.fromarray(new_fly.astype(np.uint8)).save(dst + '/fondo_vuelo.webp', quality=95)
Image.fromarray(new_capa.round().astype(np.uint8)).save(dst + '/fondo_capa.webp', quality=92)
