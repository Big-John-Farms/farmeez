"""Ten themes (farmeez, pond, mango, orchid, chalk, fun, songkran, loykrathong, nightmarket,
muaythai); every older name is still accepted without an error, `tuktuk` normalizes to `fun`
and `lotus` normalizes to orchid (the nearest new themes)."""

import pytest

from app.schemas import LEGACY_THEME_NAMES, THEME_NAMES, SettingsUpdate, UserUpdate


def test_six_theme_names_are_accepted():
    assert THEME_NAMES == ("farmeez", "pond", "mango", "orchid", "chalk", "fun", "songkran", "loykrathong", "nightmarket", "muaythai")
    for theme in THEME_NAMES:
        assert UserUpdate(theme=theme).theme == theme
        assert SettingsUpdate(default_theme=theme).default_theme == theme


@pytest.mark.parametrize("theme", [t for t in LEGACY_THEME_NAMES if t not in ("lotus", "tuktuk")])
def test_old_theme_names_are_still_accepted_and_kept(theme):
    # The phone app still sends these; they are stored as sent, no error.
    assert UserUpdate(theme=theme).theme == theme
    assert SettingsUpdate(default_theme=theme).default_theme == theme


def test_legacy_lotus_maps_to_orchid():
    assert UserUpdate(theme="lotus").theme == "orchid"
    assert SettingsUpdate(default_theme="lotus").default_theme == "orchid"


def test_legacy_tuktuk_maps_to_fun():
    assert UserUpdate(theme="tuktuk").theme == "fun"
    assert SettingsUpdate(default_theme="tuktuk").default_theme == "fun"
