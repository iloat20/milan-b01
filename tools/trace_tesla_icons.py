"""Trace Tesla home-screen glyphs from a screenshot into 24dp VectorDrawables.

This is a design-time tool; it is not part of the app build. It exists so the
icons can be re-traced if the reference screenshot changes, instead of hand
approximating the fan/lock again.
"""

from __future__ import annotations

import cv2
import numpy as np
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REF = ROOT / "docs/refs/tesla-home-black.png"
OUT = ROOT / "app/src/main/res/drawable"

# (name, x0, y0, x1, y1) around each glyph in the 1256x2760 reference.
BOXES = {
    "lock": (170, 1630, 236, 1708),
    "fan": (444, 1628, 526, 1710),
    "bolt": (738, 1628, 802, 1710),
    "sentry": (1008, 1628, 1098, 1712),
    # 下一页「控制」行左侧的正前方车头剪影，和四个快捷动作同一套灰。
    "car": (72, 1868, 148, 1928),
}
GLYPH_DP = 21.0
VIEWPORT = 24.0
UPSCALE = 4
THRESHOLD = 55
EPSILON = 0.7


def trace(name: str, box: tuple[int, int, int, int]) -> tuple[str, np.ndarray]:
    gray = cv2.imread(str(REF), cv2.IMREAD_GRAYSCALE)
    x0, y0, x1, y1 = box
    crop = gray[y0:y1, x0:x1]
    big = cv2.resize(crop, None, fx=UPSCALE, fy=UPSCALE, interpolation=cv2.INTER_CUBIC)
    mask = (big > THRESHOLD).astype(np.uint8) * 255

    contours, hierarchy = cv2.findContours(mask, cv2.RETR_CCOMP, cv2.CHAIN_APPROX_SIMPLE)
    if hierarchy is None:
        raise RuntimeError(f"no contours for {name}")

    # Measure the real glyph bounds after thresholding, in original pixels.
    ys, xs = np.where(mask > 0)
    gx0, gx1 = xs.min() / UPSCALE, xs.max() / UPSCALE
    gy0, gy1 = ys.min() / UPSCALE, ys.max() / UPSCALE
    gw, gh = gx1 - gx0 + 1, gy1 - gy0 + 1
    scale = GLYPH_DP / max(gw, gh)
    ox = (VIEWPORT - gw * scale) / 2 - gx0 * scale
    oy = (VIEWPORT - gh * scale) / 2 - gy0 * scale

    subpaths: list[str] = []
    preview = np.zeros((24 * 10, 24 * 10), np.uint8)
    for i, contour in enumerate(contours):
        if cv2.contourArea(contour) < 8:
            continue
        approx = cv2.approxPolyDP(contour, EPSILON * UPSCALE, True)
        pts = approx.reshape(-1, 2).astype(float) / UPSCALE
        px = pts[:, 0] * scale + ox
        py = pts[:, 1] * scale + oy
        d = "M" + " L".join(f"{a:.2f},{b:.2f}" for a, b in zip(px, py)) + " Z"
        subpaths.append(d)

        poly = np.stack([(pts[:, 0] * scale + ox) * 10, (pts[:, 1] * scale + oy) * 10], axis=1).astype(np.int32)
        color = 255 if hierarchy[0][i][3] == -1 else 0
        cv2.fillPoly(preview, [poly], color)

    cv2.imwrite(str(ROOT / f"docs/shots/refs/trace-{name}.png"), preview)
    return " ".join(subpaths), preview


def main() -> None:
    for name, box in BOXES.items():
        data, _ = trace(name, box)
        xml = f'''<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFFFF"
        android:fillType="evenOdd"
        android:pathData="{data}" />
</vector>
'''
        (OUT / f"ic_tesla_{name}.xml").write_text(xml, encoding="utf-8")
        print(name, len(data))


if __name__ == "__main__":
    main()
