from app.services.money_format import CURRENCY_CODE, CURRENCY_SYMBOL, THB, format_money


def test_money_format_is_baht_with_grouping_in_whole_baht():
    assert THB == "THB" and CURRENCY_CODE == "THB" and CURRENCY_SYMBOL == "฿"
    assert format_money(1250) == "฿1,250"
    assert format_money("1250.50") == "฿1,251"
    assert format_money(0) == "฿0"
    assert format_money(1234567.89) == "฿1,234,568"
    assert format_money(-1250) == "-฿1,250"
    assert format_money(1250.049) == "฿1,250"
    assert format_money(None) == "฿0"
    assert format_money("bad") == "฿0"


def test_no_money_strings_built_outside_helper():
    import pathlib
    root = pathlib.Path("app")
    helper = pathlib.Path("app/services/money_format.py")
    forbidden = ("THB", "฿", ":,.2f")
    hits = []
    if True:
        for path in root.rglob("*.py"):
            if path == helper or "tests" in path.parts or "migrations" in path.parts:
                continue
            for no, line in enumerate(path.read_text().splitlines(), 1):
                stripped = line.strip()
                if stripped.startswith("#"):
                    continue
                for token in forbidden:
                    if token in line:
                        hits.append(f"{path}:{no} {token}")
    assert hits == []
