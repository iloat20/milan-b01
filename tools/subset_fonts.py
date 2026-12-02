"""把 Google Sans Flex 裁到应用真正用到的字符集。

为什么需要这个脚本：5 个静态字重各约 126 KB，但字体自带 541 个字符（拉丁扩展、
希腊、西里尔等），应用只显示中英文、数字和少量符号。保留整包字体等于把几倍于
实际需要的字形打进 APK。

做法：
- 语料取 `app/src/main` 下全部 Kotlin/XML 文本；注释里的字符也会保留，宁可多留
  几个字形，也不让 UI 字符串出现方框。
- 字体本身没有汉字，中文继续走 Android 系统字体回退，这里只裁拉丁/符号部分。
- 保留 `tnum`（数据页数字等宽对齐依赖它）和 `kern`；保留原始 hinting，
  小字号渲染与旧包保持一致。
- 每次改完 UI 文案后重新跑本脚本，然后正常构建即可。
"""

from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
FONT_DIR = ROOT / "app" / "src" / "main" / "res" / "font"
CORPUS = ROOT / "tmp" / "font-corpus.txt"


def build_corpus() -> None:
    parts: list[str] = []
    for pattern in ("*.kt", "*.xml"):
        for file in (ROOT / "app" / "src" / "main").rglob(pattern):
            parts.append(file.read_text(encoding="utf-8", errors="ignore"))
    CORPUS.parent.mkdir(parents=True, exist_ok=True)
    CORPUS.write_text("\n".join(parts), encoding="utf-8")


def subset(font: Path) -> None:
    tmp = font.with_suffix(".subset.ttf")
    subprocess.run(
        [
            sys.executable,
            "-m",
            "fontTools.subset",
            str(font),
            f"--text-file={CORPUS}",
            f"--output-file={tmp}",
            "--layout-features=tnum,kern",
        ],
        check=True,
    )
    tmp.replace(font)
    print(f"{font.name}: -> {font.stat().st_size:,} bytes")


def main() -> None:
    build_corpus()
    for font in sorted(FONT_DIR.glob("google_sans_flex_*.ttf")):
        subset(font)


if __name__ == "__main__":
    main()
