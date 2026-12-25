"""One simple crop plan and its dated jobs (H21)

Revision ID: 0015_crop_plans
Revises: 0013_schedule_deleted
Create Date: 2026-12-23
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql

revision: str = "0015_crop_plans"
down_revision: Union[str, Sequence[str], None] = "0013_schedule_deleted"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_table(bind, table: str) -> bool:
    return table in sa.inspect(bind).get_table_names()


def upgrade() -> None:
    bind = op.get_bind()
    if _has_table(bind, "crop_plans"):
        return
    op.create_table(
        "crop_plans",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("request_id", sa.Uuid(), nullable=False),
        sa.Column("crop_name", sa.String(length=120), nullable=False),
        sa.Column("asset_id", sa.Uuid(), nullable=True),
        sa.Column("area_id", sa.Uuid(), nullable=True),
        sa.Column("start_date", sa.Date(), nullable=False),
        sa.Column("end_date", sa.Date(), nullable=True),
        sa.Column("status", sa.String(length=16), nullable=False),
        sa.Column("jobs", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.Column("task_ids", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.Column("created_by", sa.Uuid(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("closed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("rev", sa.BigInteger(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint("status IN ('active','finished','stopped')", name="ck_crop_plans_status"),
        sa.CheckConstraint("crop_name <> ''", name="ck_crop_plans_name"),
        sa.ForeignKeyConstraint(["asset_id"], ["assets.id"], ondelete="SET NULL"),
        sa.ForeignKeyConstraint(["area_id"], ["areas.id"], ondelete="SET NULL"),
        sa.ForeignKeyConstraint(["created_by"], ["users.id"], ondelete="SET NULL"),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("request_id", name="uq_crop_plans_request_id"),
    )
    op.create_index("ix_crop_plans_rev", "crop_plans", ["rev"])
    op.create_index("ix_crop_plans_status", "crop_plans", ["status"])


def downgrade() -> None:
    bind = op.get_bind()
    if not _has_table(bind, "crop_plans"):
        return
    # Never drop a plan or its job snapshot while rows exist.
    count = bind.execute(sa.text("SELECT count(*) FROM crop_plans")).scalar_one()
    if count:
        raise RuntimeError(f"cannot downgrade: {count} crop plan(s) exist; nothing changed")
    op.drop_index("ix_crop_plans_status", table_name="crop_plans")
    op.drop_index("ix_crop_plans_rev", table_name="crop_plans")
    op.drop_table("crop_plans")
