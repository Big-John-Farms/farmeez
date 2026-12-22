"""A sale keeps the id of its one money entry

Revision ID: 0012_sale_cash_entry
Revises: 0011_sale_sources
Create Date: 2026-12-22
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0012_sale_cash_entry"
down_revision: Union[str, Sequence[str], None] = "0011_sale_sources"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("sales", sa.Column("cash_entry_id", sa.Uuid(), nullable=True))
    op.create_foreign_key(
        "sales_cash_entry_id_fkey", "sales", "cash_entries", ["cash_entry_id"], ["id"], ondelete="SET NULL"
    )
    op.create_index("uq_sales_cash_entry", "sales", ["cash_entry_id"], unique=True)


def downgrade() -> None:
    op.drop_index("uq_sales_cash_entry", table_name="sales")
    op.drop_constraint("sales_cash_entry_id_fkey", "sales", type_="foreignkey")
    op.drop_column("sales", "cash_entry_id")
