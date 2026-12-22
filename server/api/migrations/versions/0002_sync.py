"""sync schema (WP-H2)

Revision ID: 0002_sync
Revises: 25d15f1d8bc1
Create Date: 2026-12-17 00:00:00.000000

Design notes:
- `sync_state` is a single-row table. The `farmeez_bump_rev()` trigger runs
  BEFORE INSERT OR UPDATE on each synced table, locks that row while updating
  it, and copies the new rev and `now()` (updated_at) into the row. The row
  lock is held until commit, so rev order equals commit order.
- Backfill only assigns revs to existing rows. The backfill runs with the
  trigger's `NEW.updated_at := now()` line absent, so existing `assets.updated_at`
  values are kept; the updated_at columns added to the other synced tables get
  their server default at ALTER time and are also left alone. The full trigger
  function is installed after the backfill.
- Join tables (log_assets, log_photos, asset_photos) have no rev. Changes to
  them touch the parent row in the same transaction (services.sync.touch).
- Downgrade drops triggers, function, new tables, indexes and new columns in
  reverse order; existing farm data in the original columns is untouched.
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql

revision: str = "0002_sync"
down_revision: Union[str, Sequence[str], None] = "25d15f1d8bc1"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

SYNCED_TABLES = ("areas", "assets", "logs", "photos", "users")


def upgrade() -> None:
    op.create_table(
        "sync_state",
        sa.Column("id", sa.Integer(), nullable=False),
        sa.Column("rev", sa.BigInteger(), nullable=False),
        sa.PrimaryKeyConstraint("id"),
        sa.CheckConstraint("id = 1", name="ck_sync_state_single_row"),
    )
    op.execute("INSERT INTO sync_state (id, rev) VALUES (1, 0)")

    op.create_table(
        "sync_devices",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("user_id", sa.Uuid(), nullable=False),
        sa.Column("name", sa.String(length=64), nullable=True),
        sa.Column("platform", sa.String(length=16), nullable=True),
        sa.Column("app_version", sa.String(length=32), nullable=True),
        sa.Column(
            "app_capabilities",
            postgresql.JSONB(astext_type=sa.Text()),
            server_default=sa.text("'[]'::jsonb"),
            nullable=False,
        ),
        sa.Column("paired_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("last_seen_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_pull_rev", sa.BigInteger(), server_default=sa.text("0"), nullable=False),
        sa.Column("revoked_at", sa.DateTime(timezone=True), nullable=True),
        sa.ForeignKeyConstraint(["user_id"], ["users.id"]),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "pair_codes",
        sa.Column("code_hash", sa.String(length=255), nullable=False),
        sa.Column("created_by", sa.Uuid(), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("expires_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("used_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("used_by_device", sa.Uuid(), nullable=True),
        sa.ForeignKeyConstraint(["created_by"], ["users.id"]),
        sa.PrimaryKeyConstraint("code_hash"),
    )

    op.create_table(
        "sync_ops",
        sa.Column("op_id", sa.Uuid(), nullable=False),
        sa.Column("device_id", sa.Uuid(), nullable=False),
        sa.Column("received_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("status", sa.String(length=12), nullable=False),
        sa.Column("result", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.ForeignKeyConstraint(["device_id"], ["sync_devices.id"]),
        sa.PrimaryKeyConstraint("op_id"),
    )

    op.create_table(
        "sync_conflicts",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("entity", sa.String(length=24), nullable=True),
        sa.Column("record_id", sa.Uuid(), nullable=True),
        sa.Column("device_id", sa.Uuid(), nullable=True),
        sa.Column("client_data", postgresql.JSONB(astext_type=sa.Text()), nullable=True),
        sa.Column("server_data", postgresql.JSONB(astext_type=sa.Text()), nullable=True),
        sa.Column("fields", postgresql.JSONB(astext_type=sa.Text()), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        sa.Column("resolved_by", sa.Uuid(), nullable=True),
        sa.Column("resolved_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("resolution", sa.String(length=16), nullable=True),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "log_inventory_usage",
        sa.Column("id", sa.Uuid(), nullable=False),
        sa.Column("log_id", sa.Uuid(), nullable=False),
        sa.Column("asset_id", sa.Uuid(), nullable=False),
        sa.Column("quantity", sa.Float(), nullable=False),
        sa.Column("unit", sa.String(length=32), server_default=sa.text("''"), nullable=False),
        sa.ForeignKeyConstraint(["asset_id"], ["assets.id"]),
        sa.ForeignKeyConstraint(["log_id"], ["logs.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "asset_photos",
        sa.Column("asset_id", sa.Uuid(), nullable=False),
        sa.Column("photo_id", sa.Uuid(), nullable=False),
        sa.ForeignKeyConstraint(["asset_id"], ["assets.id"], ondelete="CASCADE"),
        sa.ForeignKeyConstraint(["photo_id"], ["photos.id"], ondelete="CASCADE"),
        sa.PrimaryKeyConstraint("asset_id", "photo_id"),
    )

    # synced-table columns
    for table in ("areas", "logs", "photos", "users"):
        op.add_column(
            table,
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.text("now()"), nullable=False),
        )
    for table in SYNCED_TABLES:
        op.add_column(table, sa.Column("rev", sa.BigInteger(), nullable=True))
        op.add_column(table, sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True))

    op.add_column("assets", sa.Column("condition", sa.String(length=24), nullable=True))
    op.add_column("assets", sa.Column("end_reason", sa.String(length=16), nullable=True))
    op.add_column("assets", sa.Column("lat", sa.Float(), nullable=True))
    op.add_column("assets", sa.Column("lon", sa.Float(), nullable=True))
    op.add_column("assets", sa.Column("gps_accuracy_m", sa.REAL(), nullable=True))
    op.add_column("assets", sa.Column("client_created_at", sa.DateTime(timezone=True), nullable=True))

    op.add_column("logs", sa.Column("subtype", sa.String(length=32), nullable=True))
    op.add_column("logs", sa.Column("primary_asset_id", sa.Uuid(), nullable=True))
    op.create_foreign_key("fk_logs_primary_asset_id_assets", "logs", "assets", ["primary_asset_id"], ["id"])
    op.add_column("logs", sa.Column("finished_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("logs", sa.Column("lat", sa.Float(), nullable=True))
    op.add_column("logs", sa.Column("lon", sa.Float(), nullable=True))
    op.add_column("logs", sa.Column("supersedes_id", sa.Uuid(), nullable=True))
    op.create_foreign_key("fk_logs_supersedes_id_logs", "logs", "logs", ["supersedes_id"], ["id"])
    op.add_column(
        "logs",
        sa.Column("superseded", sa.Boolean(), server_default=sa.text("false"), nullable=False),
    )
    op.add_column("logs", sa.Column("priority", sa.String(length=8), nullable=True))
    op.add_column("logs", sa.Column("started_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("logs", sa.Column("remind_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column(
        "logs",
        sa.Column(
            "details",
            postgresql.JSONB(astext_type=sa.Text()),
            server_default=sa.text("'{}'::jsonb"),
            nullable=False,
        ),
    )

    op.add_column("photos", sa.Column("lat", sa.Float(), nullable=True))
    op.add_column("photos", sa.Column("lon", sa.Float(), nullable=True))
    op.add_column("photos", sa.Column("taken_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("photos", sa.Column("sha256", sa.String(length=64), nullable=True))

    # Backfill function (keeps updated_at values while assigning revs)
    op.execute(
        """
        CREATE FUNCTION farmeez_bump_rev() RETURNS trigger AS $$
        DECLARE
          new_rev bigint;
        BEGIN
          UPDATE sync_state SET rev = rev + 1 WHERE id = 1 RETURNING rev INTO new_rev;
          NEW.rev := new_rev;
          RETURN NEW;
        END;
        $$ LANGUAGE plpgsql
        """
    )
    for table in SYNCED_TABLES:
        op.execute(
            f"CREATE TRIGGER trg_{table}_bump_rev BEFORE INSERT OR UPDATE ON {table} "
            "FOR EACH ROW EXECUTE FUNCTION farmeez_bump_rev()"
        )

    for table in SYNCED_TABLES:
        op.execute(f"UPDATE {table} SET rev = 0 WHERE rev IS NULL")

    # Full trigger from here on: every write also refreshes updated_at.
    op.execute(
        """
        CREATE OR REPLACE FUNCTION farmeez_bump_rev() RETURNS trigger AS $$
        DECLARE
          new_rev bigint;
        BEGIN
          UPDATE sync_state SET rev = rev + 1 WHERE id = 1 RETURNING rev INTO new_rev;
          NEW.rev := new_rev;
          NEW.updated_at := now();
          RETURN NEW;
        END;
        $$ LANGUAGE plpgsql
        """
    )

    for table in SYNCED_TABLES:
        op.alter_column(table, "rev", nullable=False)
        op.create_index(f"ix_{table}_rev", table, ["rev"], unique=False)


def downgrade() -> None:
    for table in SYNCED_TABLES:
        op.drop_index(f"ix_{table}_rev", table_name=table)
        op.execute(f"DROP TRIGGER IF EXISTS trg_{table}_bump_rev ON {table}")
    op.execute("DROP FUNCTION IF EXISTS farmeez_bump_rev()")

    op.drop_table("asset_photos")
    op.drop_table("log_inventory_usage")
    op.drop_table("sync_conflicts")
    op.drop_table("sync_ops")
    op.drop_table("pair_codes")
    op.drop_table("sync_devices")
    op.drop_table("sync_state")

    op.drop_column("photos", "sha256")
    op.drop_column("photos", "taken_at")
    op.drop_column("photos", "lon")
    op.drop_column("photos", "lat")

    op.drop_constraint("fk_logs_supersedes_id_logs", "logs", type_="foreignkey")
    op.drop_constraint("fk_logs_primary_asset_id_assets", "logs", type_="foreignkey")
    op.drop_column("logs", "details")
    op.drop_column("logs", "remind_at")
    op.drop_column("logs", "started_at")
    op.drop_column("logs", "priority")
    op.drop_column("logs", "superseded")
    op.drop_column("logs", "supersedes_id")
    op.drop_column("logs", "lon")
    op.drop_column("logs", "lat")
    op.drop_column("logs", "finished_at")
    op.drop_column("logs", "primary_asset_id")
    op.drop_column("logs", "subtype")

    op.drop_column("assets", "client_created_at")
    op.drop_column("assets", "gps_accuracy_m")
    op.drop_column("assets", "lon")
    op.drop_column("assets", "lat")
    op.drop_column("assets", "end_reason")
    op.drop_column("assets", "condition")

    for table in SYNCED_TABLES:
        op.drop_column(table, "deleted_at")
        op.drop_column(table, "rev")
    for table in ("areas", "logs", "photos", "users"):
        op.drop_column(table, "updated_at")
