"""Treatment holds and weighing samples can sync (H15)

Revision ID: 0014_hold_weigh_sync
Revises: 0016_sensor_passwords
Create Date: 2026-12-23

Both tables are core tables, so their sync columns live in a core migration:
rev, updated_at and deleted_at plus the farmeez_bump_rev() trigger every
synced table uses. Purely additive; a downgrade never drops data.

Existing holds and weighing samples predate sync. They are given distinct
increasing revs in the same transaction as the column is added, so a phone
whose cursor is already past 0 receives them on its next pull. The column has
no server default: inserts get their rev from farmeez_bump_rev() like every
other synced table.
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0014_hold_weigh_sync"
down_revision: Union[str, Sequence[str], None] = "0016_sensor_passwords"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

SYNCED = ("treatment_holds", "weigh_samples")


def _cols(bind, table: str) -> set[str]:
    return {c["name"] for c in sa.inspect(bind).get_columns(table)}


def _has_index(bind, table: str, name: str) -> bool:
    return name in {i["name"] for i in sa.inspect(bind).get_indexes(table)}


def _has_trigger(bind, table: str, name: str) -> bool:
    return bind.execute(
        sa.text("SELECT 1 FROM pg_trigger WHERE tgname = :n AND tgrelid = CAST(:t AS regclass)"),
        {"n": name, "t": table},
    ).first() is not None


def _backfill_revs(bind, table: str) -> None:
    """Give every pre-sync row a distinct, increasing rev in sync order."""
    rows = bind.execute(
        sa.text(
            f"SELECT id FROM {table} WHERE rev IS NULL OR rev = 0 "
            "ORDER BY created_at NULLS FIRST, id"
        )
    ).scalars().all()
    for row_id in rows:
        new_rev = bind.execute(
            sa.text("UPDATE sync_state SET rev = rev + 1 WHERE id = 1 RETURNING rev")
        ).scalar_one()
        bind.execute(
            sa.text(f"UPDATE {table} SET rev = :rev WHERE id = :id"),
            {"rev": new_rev, "id": row_id},
        )


def upgrade() -> None:
    bind = op.get_bind()
    for table in SYNCED:
        have = _cols(bind, table)
        if "rev" not in have:
            op.add_column(table, sa.Column("rev", sa.BigInteger(), nullable=True))
        if "updated_at" not in have:
            op.add_column(table, sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False))
        if "deleted_at" not in have:
            op.add_column(table, sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True))
        _backfill_revs(bind, table)
        op.alter_column(table, "rev", existing_type=sa.BigInteger(), nullable=False)
        if not _has_trigger(bind, table, f"trg_{table}_rev"):
            op.execute(
                f"CREATE TRIGGER trg_{table}_rev BEFORE INSERT OR UPDATE ON {table} "
                "FOR EACH ROW EXECUTE FUNCTION farmeez_bump_rev()"
            )
        if not _has_index(bind, table, f"ix_{table}_rev"):
            op.create_index(f"ix_{table}_rev", table, ["rev"])


def downgrade() -> None:
    for table in SYNCED:
        op.execute(f"DROP TRIGGER IF EXISTS trg_{table}_rev ON {table}")
        op.drop_index(f"ix_{table}_rev", table_name=table)
        # The columns stay: never drop data on a downgrade.
