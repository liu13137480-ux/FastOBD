import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SS = os.path.join(ROOT, "docs", "screenshots")
OUT = os.path.join(ROOT, "docs")
MSYHBD = r"C:\Windows\Fonts\msyhbd.ttc"
MSYH = r"C:\Windows\Fonts\msyh.ttc"
BAHN = r"C:\Windows\Fonts\bahnschrift.ttf"

TEAL = (95, 243, 218)
OG = (255, 138, 76)


def font(path, size, index=0):
    return ImageFont.truetype(path, size, index=index)


def rr(img, radius):
    mask = Image.new("L", img.size, 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle([0, 0, img.size[0] - 1, img.size[1] - 1], radius=radius, fill=255)
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def bg(w, h):
    img = Image.new("RGB", (w, h), (9, 13, 18))
    d = ImageDraw.Draw(img)
    # vertical subtle gradient
    for y in range(h):
        t = y / h
        c = (int(9 + 4 * t), int(13 + 6 * t), int(18 + 8 * t))
        d.line([(0, y), (w, y)], fill=c)
    # teal glow left
    glow = Image.new("RGB", (w, h), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([-380, -260, 620, 520], fill=(10, 70, 66))
    gd.ellipse([w - 520, h - 260, w + 160, h + 260], fill=(46, 32, 12))
    glow = glow.filter(ImageFilter.GaussianBlur(120))
    img = Image.blend(img, Image.blend(img, glow, 0.55), 0.85)
    return img


def shadow(img, blur=26, alpha=120, offset=(0, 14)):
    pad = blur * 2
    sh = Image.new("RGBA", (img.size[0] + pad * 2, img.size[1] + pad * 2), (0, 0, 0, 0))
    a = Image.new("L", img.size, alpha)
    if img.mode == "RGBA":
        a = Image.composite(Image.new("L", img.size, alpha), Image.new("L", img.size, 0), img.split()[3])
    sh.paste(Image.new("RGBA", img.size, (0, 0, 0, 255)), (pad, pad), a)
    sh = sh.filter(ImageFilter.GaussianBlur(blur))
    return sh, pad, offset


def compose_banner(w=1280, h=420, out="banner.png"):
    img = bg(w, h).convert("RGBA")

    shot = Image.open(os.path.join(SS, "main-landscape.png")).convert("RGB")
    target_h = 300
    ratio = target_h / shot.size[1]
    shot = shot.resize((int(shot.size[0] * ratio), target_h), Image.LANCZOS)
    shot = rr(shot, 14)

    sh, pad, off = shadow(shot, blur=24, alpha=150, offset=(0, 12))
    sx = w - shot.size[0] - 58
    sy = (h - shot.size[1]) // 2 + 6
    img.alpha_composite(sh, (sx - pad + off[0], sy - pad + off[1]))
    img.alpha_composite(shot, (sx, sy))
    # hairline border
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([sx, sy, sx + shot.size[0] - 1, sy + shot.size[1] - 1], radius=14,
                        outline=(255, 255, 255, 38), width=1)

    d.text((62, 96), "FastOBD", font=font(BAHN, 76), fill=(255, 255, 255))
    d.text((66, 196), "Android 车况仪表盘", font=font(MSYHBD, 30), fill=TEAL)
    d.text((66, 246), "把车的实时数据变成一块可自定义的仪表盘", font=font(MSYH, 19), fill=(178, 190, 198))
    d.text((66, 286), "97 项参数  ·  OBD-II  ·  蓝牙 / USB / Wi-Fi  ·  0-100 加速测试  ·  MIT 开源",
           font=font(MSYH, 16), fill=(128, 140, 150))
    img.convert("RGB").save(os.path.join(OUT, out), quality=95)
    print("ok", out, shot.size)


def compose_social(w=1280, h=640, out="social-preview.png"):
    img = bg(w, h).convert("RGBA")
    d = ImageDraw.Draw(img)
    d.text((70, 92), "FastOBD", font=font(BAHN, 92), fill=(255, 255, 255))
    d.text((74, 205), "Android 车况仪表盘", font=font(MSYHBD, 38), fill=TEAL)
    d.text((74, 268), "OBD-II 实时数据 · 可拖拽卡片 · 桌面悬浮栏 · 加速测试", font=font(MSYH, 22), fill=(180, 192, 200))

    shots = ["speed-landscape.png", "main-landscape.png", "settings-portrait.png"]
    target_h = 250 if False else 260
    thumbs = []
    for s in shots:
        im = Image.open(os.path.join(SS, s)).convert("RGB")
        r = target_h / im.size[1]
        im = im.resize((int(im.size[0] * r), target_h), Image.LANCZOS)
        thumbs.append(rr(im, 12))

    total_w = sum(t.size[0] for t in thumbs) + 18 * (len(thumbs) - 1)
    x = (w - total_w) // 2
    y = h - target_h - 56
    for t in thumbs:
        sh, pad, off = shadow(t, blur=18, alpha=140, offset=(0, 10))
        img.alpha_composite(sh, (x - pad + off[0], y - pad + off[1]))
        img.alpha_composite(t, (x, y))
        ImageDraw.Draw(img).rounded_rectangle([x, y, x + t.size[0] - 1, y + t.size[1] - 1],
                                              radius=12, outline=(255, 255, 255, 40), width=1)
        x += t.size[0] + 18
    img.convert("RGB").save(os.path.join(OUT, out), quality=95)
    print("ok", out, total_w)


if __name__ == "__main__":
    for n in ["main-landscape.png", "speed-landscape.png", "settings-portrait.png"]:
        print(n, Image.open(os.path.join(SS, n)).size)
    compose_banner()
    compose_social()
