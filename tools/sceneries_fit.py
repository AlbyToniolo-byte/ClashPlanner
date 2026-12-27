"""Misura dove cade la zona edificabile in ogni miniatura e la scrive in sceneries.json («fits»: x, y, larghezza, inclinazione).

Quasi tutti gli scenari disegnano una casella per tile. La trasformata di Fourier ne dà il passo e la fase: la zona è larga 44
passi e il suo centro è il vertice della griglia più vicino al centro comune delle miniature. Le miniature non hanno tutte la
stessa inquadratura, quindi una misura sola non basta. Serve numpy e Pillow: python tools/sceneries_fit.py [foglio.png]
Il foglio mostra i contorni trovati, da riguardare quando si aggiungono scenari.
"""
import io, json, pathlib, sys, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
import numpy as np
from PIL import Image, ImageDraw

FILE = pathlib.Path(__file__).parent.parent / "app/src/main/assets/sceneries.json"
W, H, TILES = 714, 490, 44
CX, CY = 355.5, 244.5  # centro comune: ci cade il segnalino al centro del villaggio, dove è disegnato
Y, X = np.mgrid[:H, :W].astype(float)
R = np.abs(X - CX) / 250 + np.abs(Y - CY) / 187
WINDOW = np.where(R < 1, np.cos(np.pi * R / 2) ** 2, 0)

# Base del costruttore: 34 tile, non 44. Si allinea la zona che si vede, misurata su classic e crystal caverns.
BUILDER = dict.fromkeys(("classic_scenery", "crystal_caverns_scenery", "of_the_north_scenery"), (356.5, 236.7, 520.5, 0.75))
# Centri letti a occhio: a mattonelle la fase è incerta di mezza casella, e in fire and ice il centro è spostato.
CENTERS = {
    "anime_fury_scenery": (355.9, 246.0),
    "barbarian's_odyssey_scenery": (357.3, 246.6),
    "desert_nights_scenery": (356.2, 245.2),
    "fire_and_ice_scenery": (349.2, 245.0),
}


def blur(a, k):
    for ax in (0, 1):
        c = np.cumsum(np.pad(a, [(k + 1, k) if i == ax else (0, 0) for i in (0, 1)], mode="edge"), axis=ax)
        n = c.shape[ax]
        a = (np.take(c, range(2 * k + 1, n), axis=ax) - np.take(c, range(n - 2 * k - 1), axis=ax)) / (2 * k + 1)
    return a


def dft(a, fx, fy):
    return np.exp(-2j * np.pi * np.outer(fy, Y[:, 0] - CY)) @ (a * WINDOW) @ np.exp(-2j * np.pi * np.outer(X[0] - CX, fx))


def measure(name, image):
    if name in BUILDER:
        return BUILDER[name]
    a = np.asarray(image, float).mean(2)
    a -= blur(a, 9)  # via le ombre larghe, poi stesso contrasto ovunque
    a /= np.sqrt(blur(a * a, 15)) + 1
    ws, hs, zero = np.arange(11.5, 16, .01), np.arange(8.6, 12, .01), np.zeros(1)
    # Colori alternati: picchi sugli assi. Solo fughe tra le mattonelle: picchi in diagonale.
    across, down = np.abs(dft(a, 1 / ws, zero))[0], np.abs(dft(a, zero, 1 / hs))[:, 0]
    lines = np.abs(dft(a, 1 / ws, 1 / hs)) + np.abs(dft(a, -1 / ws, 1 / hs))
    if across.max() + down.max() > lines.max():
        w, h = ws[across.argmax()], hs[down.argmax()]
    else:
        j, i = np.unravel_index(lines.argmax(), lines.shape)
        w, h = ws[i], hs[j]
    x0 = CX - np.angle(dft(a, np.array([1 / w]), zero)[0, 0]) * w / 2 / np.pi
    y0 = CY - np.angle(dft(a, zero, np.array([1 / h]))[0, 0]) * h / 2 / np.pi
    # (x0, y0) è il centro di una casella: i vertici stanno a mezzo passo su un asse solo.
    vertices = [(x0 + i * w / 2, y0 + j * h / 2) for i in range(-3, 4) for j in range(-3, 4) if (i + j) % 2]
    x, y = CENTERS.get(name) or min(vertices, key=lambda v: np.hypot(v[0] - CX, v[1] - CY))
    return x, y, TILES * w, h / w


def main():
    data = json.loads(FILE.read_text("utf-8"))

    def load(name):
        url = f"https://raw.githubusercontent.com/ClashKingInc/ClashKingAssets/{data['sha']}/assets/sceneries/{urllib.parse.quote(name)}/thumbnail.webp"
        image = Image.open(io.BytesIO(urllib.request.urlopen(url, timeout=30).read())).convert("RGB")
        assert image.size == (W, H), f"{name}: {image.size}"
        return image

    with ThreadPoolExecutor(8) as pool:
        images = dict(zip(data["names"], pool.map(load, data["names"])))
    fits = {name: measure(name, image) for name, image in images.items()}
    data["fits"] = {n: f"{x / W:.4f},{y / H:.4f},{f / W:.4f},{t:.4f}" for n, (x, y, f, t) in fits.items()}
    FILE.write_text(json.dumps(data, indent=1, ensure_ascii=False) + "\n", "utf-8", newline="\n")
    if len(sys.argv) > 1:
        sheet = Image.new("RGB", (6 * W // 2, -(-len(fits) // 6) * H // 2))
        for i, (n, (x, y, f, t)) in enumerate(fits.items()):
            draw = ImageDraw.Draw(images[n])
            draw.polygon([(x - f / 2, y), (x, y - f * t / 2), (x + f / 2, y), (x, y + f * t / 2)], outline="red", width=2)
            draw.text((6, 6), n, fill="yellow", stroke_width=2, stroke_fill="black", font_size=22)
            sheet.paste(images[n].resize((W // 2, H // 2)), (i % 6 * W // 2, i // 6 * H // 2))
        sheet.save(sys.argv[1])


if __name__ == "__main__":
    main()
