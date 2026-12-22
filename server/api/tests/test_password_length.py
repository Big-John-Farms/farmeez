"""No password length rule: any non-empty password is fine;
only an empty password is refused. The 6-digit worker PIN is separate."""

import pytest
from pydantic import ValidationError

from app.schemas import SetupIn, UserUpdate


def test_setup_accepts_one_character_password():
    setup = SetupIn(
        farm_name="Farm",
        username="farmowner",
        display_name="Somchai",
        password="x",
    )
    assert setup.password == "x"


def test_setup_accepts_long_password():
    setup = SetupIn(
        farm_name="Farm",
        username="farmowner",
        display_name="Somchai",
        password="x" * 28,
    )
    assert setup.password == "x" * 28


def test_setup_refuses_empty_password():
    with pytest.raises(ValidationError):
        SetupIn(
            farm_name="Farm",
            username="farmowner",
            display_name="Somchai",
            password="",
        )


def test_user_update_accepts_short_password_and_none():
    assert UserUpdate(password="a").password == "a"
    assert UserUpdate(password=None).password is None
    assert UserUpdate().password is None


def test_user_update_refuses_empty_password():
    with pytest.raises(ValidationError):
        UserUpdate(password="")
