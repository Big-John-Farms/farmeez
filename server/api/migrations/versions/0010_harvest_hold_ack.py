"""A person may state that a harvest was collected after a hold release (B2.1/S2)

Revision ID: 0010_harvest_hold_ack
Revises: 0009_free_safety_basics
Create Date: 2026-12-21
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0010_harvest_hold_ack"
down_revision: Union[str, Sequence[str], None] = "0009_free_safety_basics"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_column(bind, table: str, column: str) -> bool:
    return column in {c["name"] for c in sa.inspect(bind).get_columns(table)}


def upgrade() -> None:
    bind = op.get_bind()
    if not _has_column(bind, "harvest_credits", "hold_ack_at"):
        op.add_column("harvest_credits", sa.Column("hold_ack_at", sa.DateTime(timezone=True), nullable=True))
        op.add_column("harvest_credits", sa.Column("hold_ack_by", sa.Uuid(), nullable=True))
        op.add_column("harvest_credits", sa.Column("hold_ack_note", sa.Text(), nullable=True))
        op.create_foreign_key(
            "harvest_credits_hold_ack_by_fkey", "harvest_credits", "users", ["hold_ack_by"], ["id"],
            ondelete="SET NULL",
        )


def downgrade() -> None:
    # Never drop a person's recorded statement while rows exist.
    bind = op.get_bind()
    if _has_column(bind, "harvest_credits", "hold_ack_at"):
        count = bind.execute(sa.text("SELECT count(*) FROM harvest_credits WHERE hold_ack_at IS NOT NULL")).scalar_one()
        if count:
            raise RuntimeError(f"cannot downgrade: {count} harvest(s) have a hold statement; nothing changed")
        op.drop_constraint("harvest_credits_hold_ack_by_fkey", "harvest_credits", type_="foreignkey")
        op.drop_column("harvest_credits", "hold_ack_note")
        op.drop_column("harvest_credits", "hold_ack_by")
        op.drop_column("harvest_credits", "hold_ack_at")
