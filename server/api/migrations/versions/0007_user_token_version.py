"""users.token_version: revoke sessions and device tokens on credential changes (T2)

Revision ID: 0007_user_token_version
Revises: 0006_names_and_pair_targets
Create Date: 2026-12-21
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0007_user_token_version"
down_revision: Union[str, Sequence[str], None] = "0006_names_and_pair_targets"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_column(bind, table: str, column: str) -> bool:
    return column in {c["name"] for c in sa.inspect(bind).get_columns(table)}


def upgrade() -> None:
    bind = op.get_bind()
    if not _has_column(bind, "users", "token_version"):
        op.add_column(
            "users",
            sa.Column("token_version", sa.Integer(), nullable=False, server_default="0"),
        )


def downgrade() -> None:
    bind = op.get_bind()
    if _has_column(bind, "users", "token_version"):
        op.drop_column("users", "token_version")
