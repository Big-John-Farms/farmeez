"""Per-sensor MQTT logins (H41/T7)

Revision ID: 0016_sensor_passwords
Revises: 0015_crop_plans
Create Date: 2026-12-23
"""
from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0016_sensor_passwords"
down_revision: Union[str, Sequence[str], None] = "0015_crop_plans"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_table(bind, table: str) -> bool:
    return table in sa.inspect(bind).get_table_names()


def upgrade() -> None:
    bind = op.get_bind()
    if _has_table(bind, "sensor_logins"):
        return
    op.create_table(
        "sensor_logins",
        sa.Column("device_serial", sa.String(length=64), nullable=False),
        sa.Column("username", sa.String(length=96), nullable=False),
        sa.Column("password_hash", sa.String(length=255), nullable=False),
        sa.Column("topic_root", sa.String(length=128), nullable=False),
        sa.Column("created_by", sa.Uuid(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.ForeignKeyConstraint(["device_serial"], ["devices.serial"]),
        sa.ForeignKeyConstraint(["created_by"], ["users.id"], ondelete="SET NULL"),
        sa.PrimaryKeyConstraint("device_serial"),
        sa.UniqueConstraint("username", name="uq_sensor_logins_username"),
    )


def downgrade() -> None:
    bind = op.get_bind()
    if not _has_table(bind, "sensor_logins"):
        return
    # Never drop sensor logins while rows exist.
    count = bind.execute(sa.text("SELECT count(*) FROM sensor_logins")).scalar_one()
    if count:
        raise RuntimeError(f"cannot downgrade: {count} sensor login(s) exist; nothing changed")
    op.drop_table("sensor_logins")
