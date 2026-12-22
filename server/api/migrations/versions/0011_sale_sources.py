"""A sale can come from a harvest, a stock item or a live animal (B2.3/B2.4)

Revision ID: 0011_sale_sources
Revises: 0010_harvest_hold_ack
Create Date: 2026-12-21
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0011_sale_sources"
down_revision: Union[str, Sequence[str], None] = "0010_harvest_hold_ack"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _columns(bind):
    return {c["name"]: c for c in sa.inspect(bind).get_columns("sales")}


def upgrade() -> None:
    bind = op.get_bind()
    cols = _columns(bind)
    op.alter_column("sales", "harvest_id", existing_type=sa.Uuid(), nullable=True)
    if "asset_id" not in cols:
        op.add_column("sales", sa.Column("asset_id", sa.Uuid(), nullable=True))
        op.create_foreign_key("sales_asset_id_fkey", "sales", "assets", ["asset_id"], ["id"], ondelete="SET NULL")
    if "log_id" not in cols:
        op.add_column("sales", sa.Column("log_id", sa.Uuid(), nullable=True))
        op.create_foreign_key("sales_log_id_fkey", "sales", "logs", ["log_id"], ["id"], ondelete="SET NULL")
        op.create_index("uq_sales_log", "sales", ["log_id"], unique=True)
    existing = bind.execute(sa.text(
        "SELECT 1 FROM pg_constraint WHERE conname = 'ck_sales_one_source'"
    )).first()
    if not existing:
        # Old rows all have a harvest; the rule starts with the new sources.
        op.create_check_constraint("ck_sales_one_source", "sales", "num_nonnulls(harvest_id, asset_id) <= 1 AND num_nonnulls(harvest_id, asset_id, log_id) >= 1")


def downgrade() -> None:
    bind = op.get_bind()
    rows = bind.execute(sa.text("SELECT count(*) FROM sales WHERE harvest_id IS NULL")).scalar_one()
    if rows:
        raise RuntimeError(f"cannot downgrade: {rows} sale(s) have no harvest; nothing changed")
    op.drop_constraint("ck_sales_one_source", "sales", type_="check")
    op.drop_index("uq_sales_log", table_name="sales")
    op.drop_constraint("sales_log_id_fkey", "sales", type_="foreignkey")
    op.drop_column("sales", "log_id")
    op.drop_constraint("sales_asset_id_fkey", "sales", type_="foreignkey")
    op.drop_column("sales", "asset_id")
    op.alter_column("sales", "harvest_id", existing_type=sa.Uuid(), nullable=False)
