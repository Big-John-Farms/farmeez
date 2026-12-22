import asyncio


async def test_many_requests_at_once_all_succeed(client, owner):
    """More requests than database connections (15) must queue, not lock each other out."""

    async def one():
        return (await client.get("/api/assets", headers=owner)).status_code

    codes = await asyncio.wait_for(asyncio.gather(*(one() for _ in range(40))), timeout=20)
    assert codes == [200] * 40
