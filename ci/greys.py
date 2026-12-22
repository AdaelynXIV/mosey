"""Turns Chromium's blue palette into Search's greys. Errors stay red, so they still stand out."""
import re, sys

path = sys.argv[1]
text = open(path).read()

# Lightness for each step of a colour family. 40 is the ink on white, 80 the ink on dark.
STEPS = {95: 0xF2, 90: 0xE3, 80: 0xED, 70: 0xC7, 60: 0x94, 50: 0x6E, 40: 0x17, 35: 0x24, 30: 0x30, 25: 0x33, 20: 0x26, 10: 0x17}
SURFACES = {
    "surface_tint_light": 0x8C, "surface_tint_dark": 0xD6,
    "surface_container_light": 0xF2, "surface_container_dark": 0x26,
    "surface_dark": 0x1C,
    "surface_container_low_light": 0xF7, "surface_container_low_dark": 0x21,
    "surface_container_high_light": 0xEF, "surface_container_high_dark": 0x2D,
    "surface_container_highest_light": 0xE8, "surface_container_highest_dark": 0x33,
    "surface_bright_dark": 0x3A, "surface_dim_light": 0xDA,
}
done = 0


def grey(value, alpha=""):
    return "#" + alpha + f"{value:02X}" * 3


def swap(m):
    global done
    name, colour = m.group(1), m.group(2)
    alpha = colour[1:3] if len(colour) == 9 else ""
    value = None
    if name.startswith("gm3_baseline_"):
        value = SURFACES.get(name[len("gm3_baseline_"):])
    elif re.match(r"baseline_(primary|secondary|tertiary)_", name) or "surface_tint" in name:
        step = re.match(r"baseline_(?:primary|secondary|tertiary)_(\d+)(.*)", name)
        if step and "_with_" not in step.group(2):
            value = STEPS.get(int(step.group(1)))
        else:
            # A mix of two colours: keep how light it is.
            r, g, b = (int(colour[-6:][i:i + 2], 16) for i in (0, 2, 4))
            value = round(0.299 * r + 0.587 * g + 0.114 * b)
    if value is None:
        return m.group(0)
    done += 1
    return f'<color name="{name}"{m.group(3) or ""}>{grey(value, alpha)}<'


text = re.sub(r'<color name="([^"]+)"(?=[^>]*>(#[0-9A-Fa-f]{6,8})<)([^>]*)>#[0-9A-Fa-f]{6,8}<', swap, text)
assert done > 50, f"only {done} colours changed"
open(path, "w").write(text)
print(f"{done} colours are grey")
