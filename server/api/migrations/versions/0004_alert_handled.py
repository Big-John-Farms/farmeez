"""alerts can be handled like a task (Hub feedback round 1, B1)

Revision ID: 0004_alert_handled
Revises: 0003_ui_prefs
Create Date: 2026-12-19 12:00:00.000000

Adds nullable columns to `alerts`: who handled it, when, and the done work
record that was created. An alert that is handled but still bad stays open;
existing rows are untouched.
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0004_alert_handled"
down_revision: Union[str, Sequence[str], None] = "0003_ui_prefs"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("alerts", sa.Column("handled_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("alerts", sa.Column("handled_by", sa.Uuid(), sa.ForeignKey("users.id"), nullable=True))
    op.add_column(
        "alerts", sa.Column("handled_log_id", sa.Uuid(), sa.ForeignKey("logs.id", ondelete="SET NULL"), nullable=True)
    )


def downgrade() -> None:
    op.drop_column("alerts", "handled_log_id")
    op.drop_column("alerts", "handled_by")
    op.drop_column("alerts", "handled_at")
