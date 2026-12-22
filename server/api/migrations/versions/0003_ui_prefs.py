"""per-user display preferences (WP-T1)

Revision ID: 0003_ui_prefs
Revises: 0002_sync
Create Date: 2026-12-17 12:00:00.000000

Adds nullable `users.theme` and `users.ui_mode` columns. NULL means "use the
farm-wide default" (settings keys `default_theme` / `default_ui_mode`).
Existing rows are untouched by the upgrade; downgrade drops both columns.
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0003_ui_prefs"
down_revision: Union[str, Sequence[str], None] = "0002_sync"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("users", sa.Column("theme", sa.String(length=16), nullable=True))
    op.add_column("users", sa.Column("ui_mode", sa.String(length=16), nullable=True))


def downgrade() -> None:
    op.drop_column("users", "ui_mode")
    op.drop_column("users", "theme")
