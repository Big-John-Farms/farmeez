"""Privacy merge for restricted writes must not wipe hidden fields or containers."""

from app.services import privacy


def test_worker_container_replacement_cannot_wipe_hidden_fields():
    existing = {"inventory": {"quantity": 100, "unit_cost": 5, "supplier": "Acme"}}
    for incoming in (
        {"inventory": None},
        {"inventory": "broken"},
        {"inventory": ["not", "a", "dict"]},
        {"inventory": 7},
    ):
        merged = privacy.merge_for_restricted(existing, incoming)
        assert merged == existing, (incoming, merged)


def test_worker_list_replacement_cannot_wipe_hidden_price():
    existing = {"lines": [{"id": "a", "qty": 1, "price": 5}]}
    for incoming in ({"lines": None}, {"lines": "broken"}, {"lines": {"qty": 2}}):
        merged = privacy.merge_for_restricted(existing, incoming)
        assert merged == existing, (incoming, merged)


def test_worker_dict_still_updates_visible_fields_and_keeps_hidden():
    existing = {"inventory": {"quantity": 100, "unit": "kg", "unit_cost": 5, "supplier": "Acme"}}
    merged = privacy.merge_for_restricted(existing, {"inventory": {"quantity": 90}})
    assert merged == {"inventory": {"quantity": 90, "unit": "kg", "unit_cost": 5, "supplier": "Acme"}}


def test_worker_redaction_strips_thai_money_and_contact_keys():
    d = {
        "ราคา": 1200,
        "ต้นทุน": 500,
        "ผู้ขาย": "Acme",
        "เบอร์โทร": "0800000000",
        "สี": "เขียว",
        "จำนวน": 5,
        "nested": {"เงินเดือน": "9000", "หมายเหตุ": "ok"},
    }
    out = privacy.redact_value(d)
    assert out == {"สี": "เขียว", "จำนวน": 5, "nested": {"หมายเหตุ": "ok"}}
    merged = privacy.merge_for_restricted({"ราคา": 1200, "สี": "เขียว"}, {"สี": "แดง", "ราคา": 1})
    assert merged == {"ราคา": 1200, "สี": "แดง"}
