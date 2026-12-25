#!/usr/bin/env python3
"""Generate web/src/theme/tokens.css from design-tokens/farmeez.tokens.json.

Fails (exit 1) when any contrast rule from build plan 5b.2a rules 1-2 is
violated in any of the 12 theme/mode combinations (6 themes x dark/light). Run from the repo root:

    python3 tools/tokens_to_css.py

The same contrast core is duplicated in the Android repo's
tools/tokens_to_kotlin.py; keep the two in step.
"""

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOKENS = ROOT / "design-tokens" / "farmeez.tokens.json"
OUT = ROOT / "web" / "src" / "theme" / "tokens.css"

THEMES = ("farmeez", "pond", "mango", "orchid", "chalk", "fun", "songkran", "loykrathong", "nightmarket", "muaythai")
MODES = ("dark", "light")
REQUIRED = (
    "bg", "surface", "raised", "line", "ink", "muted", "primary", "on-primary",
    "accent", "band", "on-band", "status-ok", "status-warn", "status-overdue",
    "status-water", "status-big", "alarm", "on-alarm",
)
STATUS = ("status-ok", "status-warn", "status-overdue", "status-water", "status-big")
# Plan 5b rule 2 says 12% status mixed into bg, but at 12% teak/light
# status-ok on its soft chip is 4.34:1 (< 4.5:1). 8% passes all 8
# combinations (worst 4.56:1) without touching the normative token values.
# Deviation recorded in WP- HANDOFF for Claude's audit (decision S-6).
SOFT_MIX = 0.08
# Money chart bars (in = blue, out = orange): the same pair for every theme, one pair per mode.
# They must stay readable (3:1, graphic objects) on bg and surface of all 12 combinations.
MONEY = {"dark": ("#3A93C8", "#D07F2A"), "light": ("#1F7FA8", "#B5651D")}
# Light really means light: page about L* 97 or more, cards pure white.
LIGHT_BG_MIN_LSTAR = 96.5


def hex_rgb(value: str) -> tuple[int, int, int]:
    v = value.lstrip("#")
    return int(v[0:2], 16), int(v[2:4], 16), int(v[4:6], 16)


def luminance(rgb: tuple[int, int, int]) -> float:
    def channel(c: int) -> float:
        s = c / 255.0
        return s / 12.92 if s <= 0.04045 else ((s + 0.055) / 1.055) ** 2.4

    r, g, b = (channel(c) for c in rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def lightness(value: str) -> float:
    """CIE L* (0 black to 100 white)."""
    y = luminance(hex_rgb(value))
    return 116 * (y ** (1 / 3)) - 16 if y > 0.008856 else 903.3 * y


def contrast(a: str, b: str) -> float:
    la, lb = luminance(hex_rgb(a)), luminance(hex_rgb(b))
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def soft_hex(status: str, bg: str) -> str:
    srgb, brgb = hex_rgb(status), hex_rgb(bg)
    mixed = tuple(round(SOFT_MIX * s + (1 - SOFT_MIX) * b) for s, b in zip(srgb, brgb))
    return "#{:02X}{:02X}{:02X}".format(*mixed)


def load_tokens(path: Path = TOKENS) -> dict[str, dict[str, dict[str, str]]]:
    """Return {theme: {mode: {token: hex}}} validated for completeness."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    tokens: dict[str, dict[str, dict[str, str]]] = {}
    for theme in THEMES:
        if theme not in raw:
            raise ValueError(f"missing theme {theme!r} in {path}")
        tokens[theme] = {}
        for mode in MODES:
            group = raw[theme].get(mode)
            if group is None:
                raise ValueError(f"missing mode {mode!r} for theme {theme!r}")
            values = {}
            for name in REQUIRED:
                entry = group.get(name)
                if entry is None or "$value" not in entry:
                    raise ValueError(f"missing token {name!r} in {theme}/{mode}")
                values[name] = entry["$value"].upper()
            tokens[theme][mode] = values
    return tokens


def contrast_failures(tokens: dict[str, dict[str, dict[str, str]]]) -> list[str]:
    failures: list[str] = []

    def check(theme: str, mode: str, fg_name: str, fg: str, bg_name: str, bg: str, minimum: float) -> None:
        ratio = contrast(fg, bg)
        if ratio < minimum:
            failures.append(
                f"{theme}/{mode}: {fg_name} on {bg_name} = {ratio:.2f}:1 < {minimum}:1"
            )

    for theme in THEMES:
        for mode in MODES:
            t = tokens[theme][mode]
            check(theme, mode, "ink", t["ink"], "bg", t["bg"], 7.0)
            check(theme, mode, "ink", t["ink"], "surface", t["surface"], 7.0)
            for name in ("muted", "primary", *STATUS):
                check(theme, mode, name, t[name], "bg", t["bg"], 4.5)
                check(theme, mode, name, t[name], "surface", t["surface"], 4.5)
            check(theme, mode, "on-primary", t["on-primary"], "primary", t["primary"], 4.5)
            check(theme, mode, "on-band", t["on-band"], "band", t["band"], 4.5)
            check(theme, mode, "on-alarm", t["on-alarm"], "alarm", t["alarm"], 4.5)
            for name, color in zip(("money-in", "money-out"), MONEY[mode]):
                check(theme, mode, name, color, "bg", t["bg"], 3.0)
                check(theme, mode, name, color, "surface", t["surface"], 3.0)
            if mode == "light":
                if lightness(t["bg"]) < LIGHT_BG_MIN_LSTAR:
                    failures.append(f"{theme}/light: bg L* {lightness(t['bg']):.1f} < {LIGHT_BG_MIN_LSTAR} (not really light)")
                if t["surface"] != "#FFFFFF":
                    failures.append(f"{theme}/light: surface {t['surface']} is not pure white")
                check(theme, mode, "line", t["line"], "surface", t["surface"], 2.0)
            for name in STATUS:
                soft = soft_hex(t[name], t["bg"])
                check(theme, mode, name, t[name], f"{name}-soft", soft, 4.5)
                check(theme, mode, "ink", t["ink"], f"{name}-soft", soft, 4.5)
    return failures


def render_css(tokens: dict[str, dict[str, dict[str, str]]]) -> str:
    lines = [
        "/* Generated by tools/tokens_to_css.py from design-tokens/farmeez.tokens.json.",
        "   Do not edit by hand; edit the token file and regenerate. */",
        "",
        "/* Default before the app sets data-theme/data-mode: Farmeez dark. */",
        ":root {",
    ]
    default = tokens["farmeez"]["dark"]
    lines.append("  color-scheme: dark;")
    for name in REQUIRED:
        lines.append(f"  --{name}: {default[name]};")
    for name in STATUS:
        lines.append(f"  --{name}-soft: {soft_hex(default[name], default['bg'])};")
    lines.append(f"  --money-in: {MONEY['dark'][0]};")
    lines.append(f"  --money-out: {MONEY['dark'][1]};")
    lines.append("}")
    lines.append("")
    for theme in THEMES:
        for mode in MODES:
            t = tokens[theme][mode]
            # `.theme-scope` paints a small preview (the Settings swatch cards) in another theme.
            lines.append(f':root[data-theme="{theme}"][data-mode="{mode}"],')
            lines.append(f'.theme-scope[data-theme="{theme}"][data-mode="{mode}"] {{')
            lines.append(f"  color-scheme: {mode};")
            for name in REQUIRED:
                lines.append(f"  --{name}: {t[name]};")
            for name in STATUS:
                lines.append(f"  --{name}-soft: {soft_hex(t[name], t['bg'])};")
            lines.append(f"  --money-in: {MONEY[mode][0]};")
            lines.append(f"  --money-out: {MONEY[mode][1]};")
            lines.append("}")
            lines.append("")
    return "\n".join(lines)


def main() -> int:
    tokens = load_tokens()
    failures = contrast_failures(tokens)
    if failures:
        print("contrast check FAILED:", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        return 1
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(render_css(tokens), encoding="utf-8")
    print(f"contrast ok ({len(THEMES) * len(MODES)} combinations); wrote {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
