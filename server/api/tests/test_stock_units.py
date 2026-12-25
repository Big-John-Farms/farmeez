"""H5: stock numbers with units - one base unit, legacy prices in their written unit, no fake zeros."""

import uuid
from datetime import date
from decimal import Decimal

from app.models import Asset, StockMove
from app.services import stock


def _asset(unit: str | None = None, **details) -> Asset:
    asset = Asset(type="inventory", name="Feed", code=f"T-{uuid.uuid4().hex[:6]}",
                  details={"inventory": {**({"unit": unit} if unit else {}), **details}})
    asset.id = uuid.uuid4()
    return asset


def _move(asset: Asset, delta, unit: str, **kw) -> StockMove:
    return StockMove(id=uuid.uuid4(), item_asset_id=asset.id, delta=delta, unit=unit,
                     reason="adjustment", day=date(2031, 5, 1), **kw)


def test_no_item_unit_uses_the_first_move_unit():
    asset = _asset()
    moves = [_move(asset, 1000, "g"), _move(asset, 1, "kg")]
    included, excluded, label = stock.counted_moves(asset, moves)
    assert excluded == 0
    assert label == "g"
    assert sum(delta for _m, delta in included) == Decimal("2000.000")


def test_legacy_unit_cost_is_priced_in_its_written_unit():
    asset = _asset("kg")
    move = _move(asset, 1000, "g", unit_cost=Decimal("0.01"))
    rows = stock.stock_levels([move], {asset.id: asset})
    assert rows[0]["quantity"] == Decimal("1.000")
    assert rows[0]["stock_value"] == Decimal("10.00")


def test_unreadable_amount_and_rounding_to_zero_are_excluded():
    asset = _asset("kg")
    moves = [_move(asset, "not-a-number", "kg"), _move(asset, Decimal("0.4"), "g"), _move(asset, 2, "kg")]
    included, excluded, _label = stock.counted_moves(asset, moves)
    assert excluded == 2
    assert [delta for _m, delta in included] == [Decimal("2")]


def test_plain_same_unit_totals_are_unchanged():
    asset = _asset("kg")
    moves = [
        _move(asset, 10, "kg", total_cost=Decimal("200")),
        _move(asset, 5, "kg", unit_cost=Decimal("10")),
    ]
    rows = stock.stock_levels(moves, {asset.id: asset})
    assert rows[0]["quantity"] == Decimal("15.000")
    assert rows[0]["stock_value"] == Decimal("250.00")
    assert rows[0]["excluded_moves"] == 0


def test_legacy_bag_move_with_no_bag_size_is_excluded_not_an_error():
    # Review P1: on main the old row was left out of the total; it must not raise now.
    asset = _asset("kg")
    moves = [_move(asset, 2, "bag"), _move(asset, 3, "kg")]
    included, excluded, _label = stock.counted_moves(asset, moves)
    assert excluded == 1
    assert [delta for _m, delta in included] == [Decimal("3")]
    rows = stock.stock_levels(moves, {asset.id: asset})
    assert rows[0]["quantity"] == Decimal("3.000")


def test_kg_purchase_of_a_bag_unit_item_converts_to_bags():
    """H5b: a bag-unit item bought by weight becomes bags, not a refusal."""
    asset = _asset("bag", bag_size=25)
    assert stock.convert_to_base(asset, Decimal("50"), "kg") == Decimal("2.000")
    moves = [_move(asset, Decimal("50"), "kg"), _move(asset, 1, "bag")]
    included, excluded, label = stock.counted_moves(asset, moves)
    assert excluded == 0
    assert label == "bag"
    assert sum(delta for _m, delta in included) == Decimal("3.000")
    rows = stock.stock_levels(moves, {asset.id: asset})
    assert rows[0]["quantity"] == Decimal("3.000")
    assert rows[0]["unit"] == "bag"


def test_kg_to_bag_rounds_to_the_item_step():
    asset = _asset("bag", bag_size=25)
    assert stock.convert_to_base(asset, Decimal("12.5"), "kg") == Decimal("0.500")
    # grams convert through the same bag weight.
    assert stock.convert_to_base(asset, Decimal("500"), "g") == Decimal("0.020")
    # 10 g of 25-kg bags rounds away to zero (a create_move guard refuses it).
    assert stock.convert_to_base(asset, Decimal("10"), "g") == Decimal("0.000")


def test_kg_purchase_of_a_bag_item_without_bag_weight_is_refused():
    """No bag weight means no honest bag number: the refusal stays (H5b)."""
    import pytest

    asset = _asset("bag")
    with pytest.raises(stock.StockError) as exc:
        stock.convert_to_base(asset, Decimal("50"), "kg")
    assert "bag weight" in str(exc.value)
    moves = [_move(asset, Decimal("50"), "kg"), _move(asset, 1, "bag")]
    included, excluded, _label = stock.counted_moves(asset, moves)
    # Like the legacy bag-without-size move: excluded from the total, never an error.
    assert excluded == 1
    assert [delta for _m, delta in included] == [Decimal("1")]
