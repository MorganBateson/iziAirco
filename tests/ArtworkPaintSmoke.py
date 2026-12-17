"""Host-side source/state regression for IZ-083; not an Android rasterizer."""
from pathlib import Path
import re

art = Path("src/nl/iziairco/Rc2Artwork.java").read_text()
main = Path("src/nl/iziairco/MainActivity.java").read_text()
unit = art.split("private void unit(Canvas c) {", 1)[1]
casing = ("p.setShader(new LinearGradient(0,4,0,43,new int[]"
          "{0xFFFFFFFF,0xFFE6F0FC,0xFFBCD2E9},null,Shader.TileMode.CLAMP));")
# Check exact painter order and the actual opacity at the opaque casing draw.
shadow = re.search(r"for\(int i=5;i>=0;i--\)\s*\{\s*p.setColor\((0x[0-9A-Fa-f]+)\);\s*"
                   r"c.drawRoundRect\(6-i\*\.65f,11\+i\*\.5f,138\+i\*\.65f,46\+i\*\.8f,9,9,p\);\s*\}", unit)
assert shadow, "six existing shadow layers and coordinates"
tail = unit[shadow.end():]
assert casing in tail, "approved casing gradient stops"
pre_draw = tail.split(casing, 1)[0]
assert re.fullmatch(r"\s*//[^\n]*\n\s*p.setAlpha\(255\);\s*", pre_draw), "restore alpha immediately before casing shader"
assert "c.drawRoundRect(6,5,138,45,8,8,p);p.setShader(null);" in tail
# Explicitly model Paint.setColor -> Paint.setAlpha -> setShader retaining alpha.
old_alpha = (int(shadow.group(1), 16) >> 24) & 255
assert old_alpha == 16
alpha = old_alpha
for match in re.finditer(r"p.setAlpha\((\d+)\);", pre_draw):
    alpha = int(match.group(1))
assert alpha == 255, "opaque casing must not inherit translucent shadow alpha"

def composite(fg, bg, alpha):
    return tuple(round((f * alpha + b * (255 - alpha)) / 255) for f, b in zip(fg, bg))

# The middle stop of the casing is opaque #E6F0FC over any card/shadow.
middle = (230, 240, 252)
for bg in ((200, 220, 240), (120, 157, 199), (255, 255, 255)):
    for _ in range(6):
        bg = composite((36, 87, 136), bg, old_alpha)
    old = composite(middle, bg, old_alpha)
    fixed = composite(middle, bg, alpha)
    assert fixed == middle and old != fixed
    assert all(f > o for f, o in zip(fixed, old)), "no dark shadow modulation of casing"
# Preserve existing unit/air geometry, shadow, linework and indicator, and both call sites.
for snippet in (
    'getWidth()/144f,getHeight()/("air".equals(kind)?84f:54f)',
    'new LinearGradient(0,39,0,81,0xCC328FE1,0x000D8EEA,Shader.TileMode.CLAMP)',
    'for(int i=0;i<7;i++)', 'float x=26+i*15, spread=(i-3)*7;',
    'beam.lineTo(x+spread+14,81);beam.lineTo(x+spread-7,81);',
    'p.setColor(0xFFB0C7E0);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);',
    'p.setColor(0xFFFFFFFF);c.drawRoundRect(10,7,134,10,2,2,p);',
    'p.setColor(0xFF142841);c.drawRoundRect(13,36,131,42,3,3,p);',
    'p.setColor(0xFF58748F);c.drawRoundRect(15,40,129,42,1,1,p);',
    'p.setColor(0xFF91A9C0);c.drawRoundRect(110,15,124,17,1,1,p);',
):
    assert snippet in unit, snippet
assert 'new Rc2Artwork(this,"unit",NAVY),-1,wideLayout?40:45' in main
assert 'new Rc2Artwork(this,power(unit)?"air":"unit",BLUE)' in main
print("ArtworkPaintSmoke PASS: six shadows, alpha 16 -> 255, opaque light casing gradient, outline/outlet/indicator, on/off airflow and unchanged overview/detail call sites")

# IZ-084: source-derived geometry, not an Android screenshot. Each explicit
# mixed pair must be used by the same selected-ray code path, in logical order.
horizontal = main.split("private void drawHorizontal(Canvas canvas) {", 1)[1].split("private LinearLayout detailPanel()", 1)[0]
mapping = re.search(r"int active = (.*?);", horizontal, re.S).group(1)
pairs = {int(pos): (int(left), int(right)) for pos, left, right in re.findall(
    r"position == (\d+) \? \(group == 0 \? (-?\d+) : (-?\d+)\)", mapping)}
assert mapping.endswith("Integer.compare(position, 3)")
assert pairs == {2: (-1, 0), 4: (0, 1), 6: (-1, 1), 7: (1, -1)}
expected = [(-1, -1), (-1, 0), (0, 0), (0, 1), (1, 1), (-1, 1), (1, -1)]
assert "position == 0 || (position > 0 && active == ray)" in horizontal
assert "float strength = position == 5 && selected ? 9 : 6;" in horizontal
assert "float centre = group == 0 ? 13 : 30;" in horizontal
assert "float x = centre + ray * 2.7f;" in horizontal
assert "canvas.drawLine(x, 12, x + ray * strength, 20, paint);" in horizontal
assert "paint.setStrokeWidth(2.1f);" in horizontal
for position in range(8):
    fallback = (position > 3) - (position < 3)
    active = pairs.get(position, (fallback, fallback))
    if position:
        assert active == expected[position - 1]
    for group, centre in enumerate((13, 30)):
        for ray in (-1, 0, 1):
            selected = position == 0 or position > 0 and active[group] == ray
            length = 9 if position == 5 and selected else 6
            x = centre + ray * 2.7
            end = x + ray * length
            assert min(x, end) - 1.05 >= 0 and max(x, end) + 1.05 <= 43
assert len(set(expected)) == 7
assert "sweep.quadTo(21.5f, 30, 38, 23);" in horizontal
assert 'value == 0 ? t("direction.swing")' in main
assert 'value < 0 || value > total ? t("rc3.unknown")' in main
assert "unit.client.knowsHorizontalPosition(unit.frame) ? unit.frame.horizontal : unit.horizontal" in main
client = Path("src/nl/iziairco/LocalAircon.java").read_text()
assert "frame.horizontal > 0 || (frame.horizontal == 0 && horizontalReadbackSeen)" in client
assert "new DirectionIcon(count, value), 43, 30" in main
print("Horizontal vane artwork PASS: seven ordered distinct pairs, source-derived 43x30 ray bounds, unchanged Swing graphic and conservative status guard")
