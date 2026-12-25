#!/usr/bin/env python3
"""Generate FarmeezTokens.kt from design-tokens/farmeez.tokens.json.

Fails (exit 1) when any contrast rule from build plan 5b.2a rules 1-2 is
violated in any of the 20 theme/mode combinations (10 themes x dark/light). Run from the repo root:

    python3 tools/tokens_to_kotlin.py

The same contrast core is duplicated in the Hub repo's tools/tokens_to_css.py;
keep the two in step.
"""

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOKENS = ROOT / "design-tokens" / "farmeez.tokens.json"
OUT = (
    ROOT
    / "app/src/main/java/com/farmos/mobile/ui/theme/FarmeezTokens.kt"
)

THEMES = (
    "farmeez", "pond", "mango", "orchid", "chalk",
    "fun", "songkran", "loykrathong", "nightmarket", "muaythai",
)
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
# Money chart bars (in = blue, out = orange): same pair for every theme per mode.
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


def kt_color(hex_value: str) -> str:
    return f"Color(0xFF{hex_value.lstrip('#')})"


def enum_name(theme: str) -> str:
    return "FARMEZZ" if theme == "farmeez" else theme.upper()


def kt_name(token: str) -> str:
    # status-ok -> statusOk, on-primary -> onPrimary, bg -> bg
    parts = token.split("-")
    return parts[0] + "".join(p.title() for p in parts[1:])


def render_kotlin(tokens: dict[str, dict[str, dict[str, str]]]) -> str:
    lines = [
        "// Generated by tools/tokens_to_kotlin.py from design-tokens/farmeez.tokens.json.",
        "// Do not edit by hand; edit the token file and regenerate.",
        "package com.farmos.mobile.ui.theme",
        "",
        "import androidx.compose.ui.graphics.Color",
        "",
        "enum class FarmeezThemeName { " + ", ".join(enum_name(t) for t in THEMES) + " }",
        "",
        "enum class UiMode { DARK, LIGHT, SYSTEM }",
        "",
        "/** One theme/mode combination of the Farmeez design tokens (design 5, ten themes). */",
        "data class FarmeezColors(",
    ]
    for name in REQUIRED:
        lines.append(f"    val {kt_name(name)}: Color,")
    for name in STATUS:
        lines.append(f"    val {kt_name(name)}Soft: Color,")
    lines.append(")")
    lines.append("")
    for theme in THEMES:
        for mode in MODES:
            t = tokens[theme][mode]
            const = f"Farmeez{theme.title()}{mode.title()}"
            lines.append(f"val {const} = FarmeezColors(")
            for name in REQUIRED:
                lines.append(f"    {kt_name(name)} = {kt_color(t[name])},")
            for name in STATUS:
                lines.append(f"    {kt_name(name)}Soft = {kt_color(soft_hex(t[name], t['bg']))},")
            lines.append(")")
            lines.append("")
    lines.append("fun farmeezColors(theme: FarmeezThemeName, dark: Boolean): FarmeezColors = when (theme) {")
    for theme in THEMES:
        lines.append(
            f"    FarmeezThemeName.{enum_name(theme)} -> if (dark) Farmeez{theme.title()}Dark else Farmeez{theme.title()}Light"
        )
    lines.append("}")
    lines.append("")
    lines.append("/** Critical-alarm colours; identical in every theme and mode (design 5). */")
    lines.append(f"val FarmeezAlarm: Color = {kt_color('#C62814')}")
    lines.append(f"val FarmeezOnAlarm: Color = {kt_color('#FFFFFF')}")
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
    OUT.write_text(render_kotlin(tokens), encoding="utf-8")
    print(f"contrast ok ({len(THEMES) * len(MODES)} combinations); wrote {OUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
