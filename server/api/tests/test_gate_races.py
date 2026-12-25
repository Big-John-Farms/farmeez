"""Two people pressing at the same moment: still one sale and one amount."""

import asyncio
from decimal import Decimal

from .test_gate_20261225 import _animal, _ended, _hub_sale, _live_cash, _phone_log, _phone_record
from .test_h15_hold_weigh_sync import _worker_device
from .test_sync_api import _device


async def _press(client, owner, log_id: str, action: str) -> int:
    return (await client.post(f"/api/reviews/{log_id}/{action}", headers=owner)).status_code


async def test_two_approvals_at_once_book_once(client, owner):
    phone = await _worker_device(client, owner)
    for _ in range(5):
        cow = await _animal(client, owner)
        data = _phone_log(cow, "SALE", "300")
        await _phone_record(client, phone, data)
        codes = await asyncio.gather(*[_press(client, owner, data["id"], "approve") for _ in range(4)])
        assert set(codes) == {200}, codes
        assert await _live_cash(asset_id=cow) == [Decimal("300.00")]


async def test_approve_and_reject_at_once_agree(client, owner):
    phone = await _worker_device(client, owner)
    for _ in range(5):
        cow = await _animal(client, owner)
        data = _phone_log(cow, "SALE", "300")
        await _phone_record(client, phone, data)
        yes, no = await asyncio.gather(
            _press(client, owner, data["id"], "approve"), _press(client, owner, data["id"], "reject")
        )
        assert sorted((yes, no)) == [200, 409]
        cash, ended = await _live_cash(asset_id=cow), (await _ended(cow))[0]
        assert (cash, ended) == (([Decimal("300.00")], "sold") if yes == 200 else ([], "active"))


async def test_hub_sale_and_phone_sale_at_once_count_once(client, owner):
    phone = await _device(client, owner)
    for _ in range(5):
        cow = await _animal(client, owner)
        await asyncio.gather(_hub_sale(client, owner, cow), _phone_record(client, phone, _phone_log(cow, "SALE", "125")))
        assert len(await _live_cash(asset_id=cow)) == 1


async def test_approving_two_sales_of_one_animal_at_once_counts_once(client, owner):
    one, two = await _worker_device(client, owner), await _worker_device(client, owner)
    for _ in range(5):
        cow = await _animal(client, owner)
        a, b = _phone_log(cow, "SALE", "300"), _phone_log(cow, "SALE", "310")
        await _phone_record(client, one, a)
        await _phone_record(client, two, b)
        for _ in range(2):
            await asyncio.gather(_press(client, owner, a["id"], "approve"), _press(client, owner, b["id"], "approve"))
        assert len(await _live_cash(asset_id=cow)) == 1
