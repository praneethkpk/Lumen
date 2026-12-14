# Lumen App Icon Design — "Focused Beam"

## Design Concept
A focused beam of light cutting through darkness — representing Lumen's purpose: illumination in the dark (instant search/answers).

## Visual Design

### Primary Icon (256x256)
- **Background**: Deep warm black `#0a0c0f` (matching UI base)
- **Center**: A sharp, focused beam of gold-amber light `#d4a843`
- **Beam shape**: Narrow vertical cone/triangle pointing upward, fading to transparent at edges
- **Glow**: Subtle outer glow on the beam `#d4a843` at 20% opacity
- **Center dot**: Small bright point `#fff8e7` at the beam origin

### Alternative (App Store / Windows)
- Square with rounded corners (Windows 11 style)
- Same beam motif, centered
- Padding: 15% from edges

### Color Palette
- Base: `#0a0c0f`
- Beam: `#d4a843` (gold-amber primary)
- Beam glow: `#d4a843` @ 20%
- Hotspot: `#fff8e7` (near-white warm)
- Optional accent: `#7c4dff` (violet) for AI mode indicator (small indicator dot)

### Sizes Required (ICO multi-resolution)
- 256x256 (high-DPI)
- 128x128
- 64x64
- 48x48
- 32x32
- 16x16

### SVG Source (for scaling)
```svg
<svg viewBox="0 0 256 256" xmlns="http://www.w3.org/2000/svg">
  <!-- Background -->
  <rect width="256" height="256" fill="#0a0c0f"/>
  
  <!-- Beam glow -->
  <defs>
    <radialGradient id="beamGlow" cx="50%" cy="85%" r="40%">
      <stop offset="0%" stop-color="#d4a843" stop-opacity="0.3"/>
      <stop offset="60%" stop-color="#d4a843" stop-opacity="0.1"/>
      <stop offset="100%" stop-color="#d4a843" stop-opacity="0"/>
    </radialGradient>
  </defs>
  
  <!-- Beam cone -->
  <polygon points="128,40 100,200 156,200" fill="url(#beamGlow)"/>
  
  <!-- Beam core -->
  <polygon points="128,60 112,190 144,190" fill="#d4a843">
    <animate attributeName="opacity" values="1;0.8;1" dur="3s" repeatCount="indefinite"/>
  </polygon>
  
  <!-- Origin hotspot -->
  <circle cx="128" cy="195" r="6" fill="#fff8e7">
    <animate attributeName="r" values="6;4;6" dur="2s" repeatCount="indefinite"/>
    <animate attributeName="opacity" values="1;0.7;1" dur="2s" repeatCount="indefinite"/>
  </circle>
</svg>
```

## Usage
- Windows: `assets/lumen.ico` (multi-resolution ICO)
- Build script: `scripts/build-installer.ps1` references `--icon assets/lumen.ico`
- Tray icon: Uses same ICO at 16x16/32x32

## Design Principles
1. **Single memorable element** — the beam
2. **Brand color only** — gold-amber `#d4a843` on `#0a0c0f`
3. **No text, no gradients** — pure geometry
4. **Works at 16x16** — beam recognizable as vertical line with glow
5. **Animated in SVG** — subtle pulse on hotspot for living feel