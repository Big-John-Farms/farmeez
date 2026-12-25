"""A schedule can be marked hidden without losing its rows (H16/D11)

Revision ID: 0013_schedule_deleted
Revises: 0012_sale_cash_entry
Create Date: 2026-12-23
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0013_schedule_deleted"
down_revision: Union[str, Sequence[str], None] = "0012_sale_cash_entry"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_column(bind, table: str, column: str) -> bool:
    return column in {c["name"] for c in sa.inspect(bind).get_columns(table)}


def upgrade() -> None:
    bind = op.get_bind()
    if not _has_column(bind, "schedules", "deleted_at"):
        op.add_column("schedules", sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True))


def downgrade() -> None:
    bind = op.get_bind()
    if _has_column(bind, "schedules", "deleted_at"):
        op.drop_column("schedules", "deleted_at")
