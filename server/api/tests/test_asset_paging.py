"""W29-BF: asset paging covers farms with more than 1000 items and is stable."""

import uuid

from sqlalchemy import delete

from app.db import SessionLocal
from app.models import Asset


async def test_asset_paging_covers_more_than_1000_rows(client, owner):
    tag = f"APG{uuid.uuid4().hex[:8]}"
    total = 1005
    async with SessionLocal() as session:
        rows = [
            Asset(
                code=f"{tag}-{i:04d}",
                type="inventory",
                name=f"{tag} item {i:04d}",
                status="active",
            )
            for i in range(total)
        ]
        session.add_all(rows)
        await session.commit()
        ids = {str(r.id) for r in rows}
    try:
        first = await client.get(
            "/api/assets", params={"q": tag, "limit": 1000, "offset": 0}, headers=owner
        )
        assert first.status_code == 200, first.text
        second = await client.get(
            "/api/assets", params={"q": tag, "limit": 1000, "offset": 1000}, headers=owner
        )
        assert second.status_code == 200, second.text
        page1, page2 = first.json(), second.json()
        assert len(page1) == 1000
        assert len(page2) == total - 1000
        seen = [a["id"] for a in page1 + page2]
        assert len(set(seen)) == total
        assert set(seen) == ids
    finally:
        async with SessionLocal() as session:
            await session.execute(delete(Asset).where(Asset.id.in_(ids)))
            await session.commit()


async def test_asset_paging_is_stable_when_names_match(client, owner):
    tag = f"APT{uuid.uuid4().hex[:8]}"
    name = f"{tag} same name"
    total = 1001
    async with SessionLocal() as session:
        rows = [
            Asset(
                code=f"{tag}-{i:04d}",
                type="inventory",
                name=name,
                status="active",
            )
            for i in range(total)
        ]
        session.add_all(rows)
        await session.commit()
        ids = {str(r.id) for r in rows}
    try:
        page1 = (
            await client.get(
                "/api/assets", params={"q": tag, "limit": 1000, "offset": 0}, headers=owner
            )
        ).json()
        page2 = (
            await client.get(
                "/api/assets", params={"q": tag, "limit": 1000, "offset": 1000}, headers=owner
            )
        ).json()
        seen = [a["id"] for a in page1 + page2]
        assert len(page1) == 1000 and len(page2) == 1
        assert len(set(seen)) == total
        assert set(seen) == ids
    finally:
        async with SessionLocal() as session:
            await session.execute(delete(Asset).where(Asset.id.in_(ids)))
            await session.commit()
