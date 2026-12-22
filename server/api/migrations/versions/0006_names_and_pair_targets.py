"""Names + one-scan pairing: users.nickname and pair_codes.target_user_id.

Revision ID: 0006_names_and_pair_targets
Revises: 0005_m25_free_features
Create Date: 2026-12-21

Additive only. Existing users keep their full display_name and get nickname NULL;
existing pair codes keep target_user_id NULL (they still need username + password).
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0006_names_and_pair_targets"
down_revision: Union[str, None] = "0005_m25_free_features"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column("users", sa.Column("nickname", sa.String(length=64), nullable=True))
    op.add_column("pair_codes", sa.Column("target_user_id", sa.UUID(), nullable=True))
    op.create_foreign_key(
        "fk_pair_codes_target_user_id", "pair_codes", "users", ["target_user_id"], ["id"], ondelete="SET NULL"
    )


def downgrade() -> None:
    op.drop_constraint("fk_pair_codes_target_user_id", "pair_codes", type_="foreignkey")
    op.drop_column("pair_codes", "target_user_id")
    op.drop_column("users", "nickname")
