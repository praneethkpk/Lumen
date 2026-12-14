#!/usr/bin/env python3
"""
Generate Lumen app icon (multi-resolution ICO) — Magnifying Lens design.
Matches the "Focused Beam" design system.
"""

from PIL import Image, ImageDraw, ImageFilter
import os

# Color palette matching the design system
BASE_BG = (0x0a, 0x0c, 0x0f)        # #0a0c0f - deep warm black
LENS_RIM = (0xd4, 0xa8, 0x43)        # #d4a843 - gold-amber primary
LENS_GLASS = (0x1a, 0x1e, 0x24, 200) # #1a1e24 - surface color, semi-transparent
LENS_HIGHLIGHT = (0xff, 0xf8, 0xe7, 180)  # #fff8e7 - warm highlight
HANDLE_COLOR = (0xd4, 0xa8, 0x43)    # #d4a843 - gold-amber
HANDLE_GLOW = (0xd4, 0xa8, 0x43, 80) # gold-amber glow

SIZES = [256, 128, 64, 48, 32, 16]

def create_icon(size):
    """Create a magnifying lens icon at the given size."""
    img = Image.new('RGBA', (size, size), BASE_BG)
    draw = ImageDraw.Draw(img)

    # Proportions
    cx = size // 2
    cy = size // 2

    # Lens circle
    lens_radius = int(size * 0.30)
    lens_center_x = cx - int(size * 0.12)
    lens_center_y = cy - int(size * 0.12)

    # Handle
    handle_width = max(2, int(size * 0.07))
    handle_length = int(size * 0.35)

    # Draw handle glow (behind handle)
    handle_img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    handle_draw = ImageDraw.Draw(handle_img)

    # Handle starts from bottom-right of lens, goes down-right at 45°
    hx1 = lens_center_x + int(lens_radius * 0.7)
    hy1 = lens_center_y + int(lens_radius * 0.7)
    hx2 = hx1 + int(handle_length * 0.7)
    hy2 = hy1 + int(handle_length * 0.7)

    # Draw handle with rounded caps
    handle_draw.line(
        [(hx1, hy1), (hx2, hy2)],
        fill=HANDLE_GLOW,
        width=handle_width + 4
    )
    handle_img = handle_img.filter(ImageFilter.GaussianBlur(radius=size * 0.02))
    img = Image.alpha_composite(img, handle_img)
    draw = ImageDraw.Draw(img)

    # Draw handle (main)
    draw.line(
        [(hx1, hy1), (hx2, hy2)],
        fill=HANDLE_COLOR,
        width=handle_width
    )

    # Draw lens rim (gold-amber ring)
    rim_width = max(2, int(size * 0.045))
    draw.ellipse([
        lens_center_x - lens_radius,
        lens_center_y - lens_radius,
        lens_center_x + lens_radius,
        lens_center_y + lens_radius
    ], outline=LENS_RIM, width=rim_width)

    # Draw lens glass (semi-transparent surface color)
    glass_radius = lens_radius - rim_width
    draw.ellipse([
        lens_center_x - glass_radius,
        lens_center_y - glass_radius,
        lens_center_x + glass_radius,
        lens_center_y + glass_radius
    ], fill=LENS_GLASS)

    # Draw highlight on glass (top-left)
    highlight_radius = int(glass_radius * 0.45)
    hx = lens_center_x - int(glass_radius * 0.4)
    hy = lens_center_y - int(glass_radius * 0.4)
    draw.ellipse([
        hx - highlight_radius,
        hy - highlight_radius,
        hx + highlight_radius,
        hy + highlight_radius
    ], fill=LENS_HIGHLIGHT)

    # Small secondary highlight (bottom-right of glass)
    sec_radius = max(1, int(size * 0.025))
    shx = lens_center_x + int(glass_radius * 0.5)
    shy = lens_center_y + int(glass_radius * 0.5)
    draw.ellipse([
        shx - sec_radius, shy - sec_radius,
        shx + sec_radius, shy + sec_radius
    ], fill=(0xff, 0xf8, 0xe7, 100))

    return img

def main():
    output_path = os.path.join(os.path.dirname(__file__), '..', 'assets', 'lumen.ico')
    output_path = os.path.abspath(output_path)

    os.makedirs(os.path.dirname(output_path), exist_ok=True)

    images = []
    for size in SIZES:
        print(f"Generating {size}x{size}...")
        img = create_icon(size)
        images.append(img)

    # Save as multi-resolution ICO
    images[0].save(
        output_path,
        format='ICO',
        sizes=[(img.width, img.height) for img in images],
        append_images=images[1:]
    )

    print(f"\nIcon saved to: {output_path}")
    print(f"Sizes: {', '.join(f'{s}x{s}' for s in SIZES)}")

if __name__ == '__main__':
    main()