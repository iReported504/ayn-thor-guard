# icons.py - makes the app's icons from the original logo (branding/logo_tg.webp).
# Run it from the project folder:   python branding/icons.py
# Needs Pillow and numpy. What it writes goes into src/res and is compiled by build.sh.
#
#   src/res/mipmap-xxxhdpi/ic_launcher_foreground.png   launcher icon foreground (108 dp canvas)
#   src/res/drawable/icon_background.xml                launcher icon background (purple gradient)
#   src/res/drawable-xxxhdpi/ic_brand.png               white silhouette for the notification and the tile (24 dp)
#   branding/icon_preview.png                           how the icon looks inside the launcher's circle
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, '..', 'src', 'res')
WHITE = (255, 255, 255)

# Launcher icon background: diagonal purple gradient, dark at the bottom left and light at the top
# right, with the logo in white on top. Each level has its name, the colour of the bottom left and
# the colour of the top right of the whole canvas. The colours are a little more extreme than what
# is seen, because the launcher only shows the centre of the canvas.
# "before" is the starting point, close to GameHub's. The other three keep its two hues (blue violet
# and purple) and lower the lightness in steps; saturation goes up a little so they do not turn grey.
LEVELS = (
    ('before', (0x45, 0x4A, 0x97), (0xA6, 0x84, 0xB6)),
    ('1', (0x2E, 0x32, 0x70), (0x92, 0x60, 0xA9)),
    ('2', (0x1C, 0x1E, 0x4F), (0x7E, 0x4A, 0x96)),
    ('3', (0x0E, 0x0F, 0x2F), (0x69, 0x39, 0x7F)),
)
# The level the app uses. Changing it here and running again rewrites icon_background.xml.
CHOSEN = '2'

original = Image.open(os.path.join(HERE, 'logo_tg.webp')).convert('RGBA')
data = np.asarray(original).astype(np.float32)

# The logo comes in purple on a transparent background: its shape is its own alpha channel, with
# the edges smoothed as they are in the original.
alpha = data[:, :, 3] / 255.0

ys, xs = np.nonzero(alpha > 0.5)
x0, x1, y0, y1 = xs.min(), xs.max(), ys.min(), ys.max()

# Centre and radius of the smallest circle that contains the logo (the centre is moved little by
# little towards the farthest point). The launcher crops the icon to a circle: the logo is centred
# in that circle.
points = np.stack([xs[::5], ys[::5]], axis=1).astype(np.float64)
center = np.array([(x0 + x1) / 2.0, (y0 + y1) / 2.0])
for i in range(1, 400):
    far = points[np.argmax(((points - center) ** 2).sum(axis=1))]
    center += (far - center) / (i + 1)
radius = math.sqrt(((points - center) ** 2).sum(axis=1).max())


def crop(side_px, radius_px, center_xy):
    """The logo inside a square canvas: its circle ends up with radius_px, centred."""
    scale = radius_px / radius
    half = (side_px / 2.0) / scale
    box = (center_xy[0] - half, center_xy[1] - half, center_xy[0] + half, center_xy[1] + half)
    layer = Image.fromarray(np.round(alpha * 255).astype(np.uint8), 'L')
    return layer.crop(tuple(int(round(v)) for v in box)).resize((side_px, side_px), Image.LANCZOS)


def save(path, mask, rgb):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image = Image.new('RGBA', mask.size, rgb + (0,))
    image.putalpha(mask)
    image.save(path, optimize=True)
    print('written', os.path.relpath(path, os.path.join(HERE, '..')), image.size)


def hex_color(rgb):
    return '#%02X%02X%02X' % rgb


# 1. Launcher icon, foreground. 108 dp canvas at 4 px per dp. Nothing inside a 33 dp radius is
#    cropped by any launcher; the logo is kept at 30 dp so it has room inside the circle.
foreground = crop(432, 30 * 4, center)
save(os.path.join(RES, 'mipmap-xxxhdpi', 'ic_launcher_foreground.png'), foreground, WHITE)

# 2. Launcher icon, background: the gradient of the chosen level, as an Android resource.
chosen = [n for n in LEVELS if n[0] == CHOSEN][0]
background_path = os.path.join(RES, 'drawable', 'icon_background.xml')
os.makedirs(os.path.dirname(background_path), exist_ok=True)
with open(background_path, 'w', encoding='utf-8', newline='\n') as f:
    f.write('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Launcher icon background: diagonal purple gradient, dark at the bottom left and light at the\n'
            '     top right. Both colours are a little more extreme than what is seen, because the launcher only\n'
            '     shows the centre of the canvas. This file is written by branding/icons.py (level "%s"). -->\n'
            '<shape xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:shape="rectangle">\n'
            '    <gradient\n'
            '        android:type="linear"\n'
            '        android:angle="45"\n'
            '        android:startColor="%s"\n'
            '        android:endColor="%s" />\n'
            '</shape>\n' % (CHOSEN, hex_color(chosen[1]), hex_color(chosen[2])))
print('written', os.path.relpath(background_path, os.path.join(HERE, '..')), hex_color(chosen[1]), hex_color(chosen[2]))

# 3. White 24 dp silhouette for the status bar and Quick Settings. Here the bounding box rules, not
#    the circle: the logo is 21 dp tall.
height = (y1 - y0 + 1)
box_center = np.array([(x0 + x1) / 2.0, (y0 + y1) / 2.0])
scale = (21 * 4) / height
half = (96 / 2.0) / scale
box = tuple(int(round(v)) for v in (box_center[0] - half, box_center[1] - half, box_center[0] + half, box_center[1] + half))
silhouette = Image.fromarray(np.round(alpha * 255).astype(np.uint8), 'L').crop(box).resize((96, 96), Image.LANCZOS)
save(os.path.join(RES, 'drawable-xxxhdpi', 'ic_brand.png'), silhouette, WHITE)


# 4. Preview: the four levels the way a launcher that crops to a circle shows them (72 dp across),
#    on black and with their name below.
def gradient(bottom_left, top_right):
    """Whole 108 dp canvas, the way Android paints a linear gradient at 45 degrees."""
    yy, xx = np.mgrid[0:432, 0:432]
    t = ((xx + (431 - yy)) / (2.0 * 431))[:, :, None]
    start = np.array(bottom_left, dtype=np.float64)
    end = np.array(top_right, dtype=np.float64)
    return Image.fromarray(np.round(start + (end - start) * t).astype(np.uint8), 'RGB')


try:
    font = ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf', 30)
except OSError:
    font = ImageFont.load_default()
STEP = 340
preview = Image.new('RGB', (len(LEVELS) * STEP + 20, 400), (0, 0, 0))
circle = Image.new('L', (432 * 4, 432 * 4), 0)
ImageDraw.Draw(circle).ellipse((72 * 4, 72 * 4, 360 * 4 - 1, 360 * 4 - 1), fill=255)
circle = circle.resize((432, 432), Image.LANCZOS)
pen = ImageDraw.Draw(preview)
for i, (name, bottom, top) in enumerate(LEVELS):
    icon = gradient(bottom, top)
    icon.paste(Image.new('RGB', (432, 432), WHITE), (0, 0), foreground)
    preview.paste(icon, (i * STEP - 36, -40), circle)
    label = name + ' (in the app)' if name == CHOSEN else name
    width = pen.textlength(label, font=font)
    pen.text((i * STEP + 180 - width / 2, 345), label, font=font, fill=(200, 200, 205))
preview.save(os.path.join(HERE, 'icon_preview.png'))
print('written branding/icon_preview.png | radius of the logo in the original', round(radius), 'px')
