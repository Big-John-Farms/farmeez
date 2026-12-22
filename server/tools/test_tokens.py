"""Generator tests: the shipped tokens pass every contrast rule, and a
mutated token file with a failing pair is rejected. Run with:

    python3 -m unittest discover -s tools -p 'test_*.py'
"""

import copy
import unittest
from pathlib import Path

from tokens_to_css import contrast_failures, lightness, load_tokens, soft_hex

ROOT = Path(__file__).resolve().parent.parent


class TestTokens(unittest.TestCase):
    def test_shipped_tokens_pass(self) -> None:
        tokens = load_tokens(ROOT / "design-tokens" / "farmeez.tokens.json")
        self.assertEqual(set(tokens), {"farmeez", "pond", "mango", "orchid", "chalk", "fun", "songkran", "loykrathong", "nightmarket", "muaythai"})
        for theme in tokens:
            self.assertEqual(set(tokens[theme].keys()), {"dark", "light"})
        self.assertEqual(contrast_failures(tokens), [])

    def test_failing_contrast_is_reported(self) -> None:
        tokens = load_tokens(ROOT / "design-tokens" / "farmeez.tokens.json")
        broken = copy.deepcopy(tokens)
        broken["farmeez"]["dark"]["ink"] = broken["farmeez"]["dark"]["bg"]
        failures = contrast_failures(broken)
        self.assertTrue(
            any("farmeez/dark" in failure and "ink" in failure for failure in failures),
            failures,
        )

    def test_light_is_really_light_and_cards_are_white(self) -> None:
        tokens = load_tokens(ROOT / "design-tokens" / "farmeez.tokens.json")
        for theme, modes in tokens.items():
            self.assertGreaterEqual(lightness(modes["light"]["bg"]), 96.5, theme)
            self.assertEqual(modes["light"]["surface"], "#FFFFFF", theme)
            self.assertLess(lightness(modes["dark"]["bg"]), 15, theme)

    def test_a_dull_light_page_is_rejected(self) -> None:
        tokens = load_tokens(ROOT / "design-tokens" / "farmeez.tokens.json")
        broken = copy.deepcopy(tokens)
        broken["pond"]["light"]["bg"] = "#DCEEEC"
        self.assertTrue(any("pond/light" in f and "not really light" in f for f in contrast_failures(broken)))

    def test_themes_are_clearly_different(self) -> None:
        tokens = load_tokens(ROOT / "design-tokens" / "farmeez.tokens.json")
        for mode in ("dark", "light"):
            for key in ("primary", "band", "bg"):
                values = [tokens[t][mode][key] for t in tokens]
                self.assertEqual(len(set(values)), len(values), f"{mode} {key} repeats")

    def test_soft_mix_is_between_status_and_bg(self) -> None:
        soft = soft_hex("#95CB05", "#06200D")
        self.assertTrue(soft.startswith("#"))
        self.assertEqual(len(soft), 7)
        self.assertNotEqual(soft, "#06200D")
        self.assertNotEqual(soft, "#95CB05")


if __name__ == "__main__":
    unittest.main()
