"""Safety basics: adopt or create holds, weighing, stock, harvest and sales (B1.1/S1)

These tables were made by an extension (ext0004, ext0012-ext0019). Core now
owns them, so every Hub has them and an existing Hub keeps its rows exactly once.

The migration only adopts or creates structure. It never converts sales or
copies rows. Every step checks what already exists, because core migrations run
before the extension chain on a Hub that may still be at an older ext000N.
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql

revision: str = "0009_free_safety_basics"
down_revision: Union[str, Sequence[str], None] = "0008_login_throttle"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def _has_table(bind, name: str) -> bool:
    return sa.inspect(bind).has_table(name)


def _columns(bind, table: str) -> set[str]:
    return {c["name"] for c in sa.inspect(bind).get_columns(table)}


def _add_column(bind, table: str, column: sa.Column) -> None:
    if _has_table(bind, table) and column.name not in _columns(bind, table):
        op.add_column(table, column)


def _has_index(bind, table: str, name: str) -> bool:
    return name in {i["name"] for i in sa.inspect(bind).get_indexes(table)}


def _index(bind, table: str, name: str, cols: list[str], unique: bool = False) -> None:
    if _has_table(bind, table) and not _has_index(bind, table, name):
        op.create_index(name, table, cols, unique=unique)


def _constraint_names(bind, table: str) -> set[str]:
    rows = bind.execute(
        sa.text("SELECT conname FROM pg_constraint WHERE conrelid = CAST(:t AS regclass)"), {"t": table}
    )
    return {r[0] for r in rows}


def _check(bind, table: str, name: str, expression: str) -> None:
    if _has_table(bind, table) and name not in _constraint_names(bind, table):
        op.create_check_constraint(name, table, expression)


def _fk(bind, table: str, name: str, cols: list[str], ref: str, ref_cols: list[str], ondelete: str) -> None:
    if _has_table(bind, table) and name not in _constraint_names(bind, table):
        op.create_foreign_key(name, table, ref, cols, ref_cols, ondelete=ondelete)


def _has_trigger(bind, table: str, name: str) -> bool:
    return bind.execute(
        sa.text("SELECT 1 FROM pg_trigger WHERE tgname = :n AND tgrelid = CAST(:t AS regclass)"),
        {"n": name, "t": table},
    ).first() is not None


def _rev_trigger(bind, table: str) -> None:
    if _has_table(bind, table) and not _has_trigger(bind, table, f"trg_{table}_rev"):
        op.execute(
            f"CREATE TRIGGER trg_{table}_rev BEFORE INSERT OR UPDATE ON {table} "
            "FOR EACH ROW EXECUTE FUNCTION farmeez_bump_rev()"
        )


def _create_treatment_holds(bind) -> None:
    if _has_table(bind, "treatment_holds"):
        return
    op.create_table(
        "treatment_holds",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("asset_id", sa.Uuid(), sa.ForeignKey("assets.id", ondelete="CASCADE"), nullable=False),
        sa.Column("product_name", sa.String(128), nullable=False),
        sa.Column("reason", sa.Text(), nullable=False),
        sa.Column("treated_on", sa.Date(), nullable=False),
        sa.Column("output_type", sa.String(64), nullable=False),
        sa.Column("release_date", sa.Date(), nullable=True),
        sa.Column("release_source", sa.Text(), nullable=False),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("created_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("released_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("released_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("release_review_note", sa.Text(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint("product_name <> ''", name="ck_treatment_holds_product"),
        sa.CheckConstraint("reason <> ''", name="ck_treatment_holds_reason"),
        sa.CheckConstraint("output_type <> ''", name="ck_treatment_holds_output"),
        sa.CheckConstraint("release_source <> ''", name="ck_treatment_holds_source"),
        sa.CheckConstraint(
            "release_date IS NULL OR release_date >= treated_on", name="ck_treatment_holds_release_range"
        ),
    )
    _index(bind, "treatment_holds", "ix_treatment_holds_asset", ["asset_id"])
    _index(bind, "treatment_holds", "ix_treatment_holds_asset_active", ["asset_id", "released_at"])


def _create_weigh_samples(bind) -> None:
    if _has_table(bind, "weigh_samples"):
        return
    op.create_table(
        "weigh_samples",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("asset_id", sa.Uuid(), sa.ForeignKey("assets.id", ondelete="CASCADE"), nullable=False),
        sa.Column("day", sa.Date(), nullable=False),
        sa.Column("sample_count", sa.Integer(), nullable=False),
        sa.Column("total_weight", sa.Numeric(14, 3), nullable=False),
        sa.Column("avg_weight", sa.Numeric(14, 3), nullable=False),
        sa.Column("unit", sa.String(32), nullable=False, server_default="kg"),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("created_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.CheckConstraint("sample_count > 0", name="ck_weigh_samples_count"),
        sa.CheckConstraint("total_weight > 0", name="ck_weigh_samples_total"),
        sa.CheckConstraint("unit <> ''", name="ck_weigh_samples_unit"),
    )
    _index(bind, "weigh_samples", "ix_weigh_samples_asset_day", ["asset_id", "day"])


def _create_harvest_credits(bind) -> None:
    if _has_table(bind, "harvest_credits"):
        return
    op.create_table(
        "harvest_credits",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("asset_id", sa.Uuid(), sa.ForeignKey("assets.id", ondelete="SET NULL"), nullable=True),
        sa.Column("log_id", sa.Uuid(), sa.ForeignKey("logs.id", ondelete="SET NULL"), nullable=True),
        sa.Column("product_name", sa.String(128), nullable=False),
        sa.Column("unit", sa.String(32), nullable=False),
        sa.Column("quantity", sa.Numeric(14, 3), nullable=False),
        sa.Column("day", sa.Date(), nullable=False),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("created_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("source_asset_ids", postgresql.JSONB(), nullable=False, server_default="[]"),
        sa.Column("disposition", sa.String(16), nullable=True),
        sa.Column("disposition_note", sa.Text(), nullable=True),
        sa.Column("disposition_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("disposition_at", sa.DateTime(timezone=True), nullable=True),
        sa.CheckConstraint("quantity > 0", name="ck_harvest_credits_quantity"),
        sa.CheckConstraint(
            "disposition IS NULL OR disposition IN ('discarded','kept_apart')",
            name="ck_harvest_credits_disposition",
        ),
    )
    _index(bind, "harvest_credits", "ix_harvest_credits_day", ["day"])
    _index(bind, "harvest_credits", "ix_harvest_credits_asset", ["asset_id"])


def _create_sales(bind) -> None:
    if _has_table(bind, "sales"):
        return
    op.create_table(
        "sales",
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("harvest_id", sa.Uuid(), sa.ForeignKey("harvest_credits.id", ondelete="CASCADE"), nullable=False),
        sa.Column("customer", sa.String(128), nullable=False),
        sa.Column("day", sa.Date(), nullable=False),
        sa.Column("quantity", sa.Numeric(14, 3), nullable=False),
        sa.Column("unit_price", sa.Numeric(12, 2), nullable=False),
        sa.Column("cash_category", sa.String(32), nullable=False, server_default="crop_sales"),
        sa.Column("note", sa.Text(), nullable=True),
        sa.Column("receipt", sa.Text(), nullable=True),
        sa.Column("created_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("receipt_photo_id", sa.Uuid(), nullable=True),
        sa.ForeignKeyConstraint(
            ["receipt_photo_id"], ["photos.id"], name="fk_sales_receipt_photo", ondelete="SET NULL"
        ),
        sa.CheckConstraint("quantity > 0", name="ck_sales_quantity"),
        sa.CheckConstraint("unit_price >= 0", name="ck_sales_unit_price"),
    )
    _index(bind, "sales", "ix_sales_harvest", ["harvest_id"])
    _index(bind, "sales", "ix_sales_day", ["day"])


def _adopt_stock_moves(bind) -> None:
    """stock_moves existed since ext0004; create it when missing, else add later columns."""
    if not _has_table(bind, "stock_moves"):
        op.create_table(
            "stock_moves",
            sa.Column("id", sa.Uuid(), primary_key=True),
            sa.Column("item_asset_id", sa.Uuid(), sa.ForeignKey("assets.id", ondelete="CASCADE"), nullable=False),
            sa.Column("delta", sa.Numeric(14, 3), nullable=False),
            sa.Column("unit", sa.String(32), nullable=False, server_default=""),
            sa.Column("reason", sa.String(64), nullable=False, server_default="adjustment"),
            sa.Column("log_id", sa.Uuid(), sa.ForeignKey("logs.id", ondelete="SET NULL"), nullable=True),
            sa.Column("day", sa.Date(), nullable=False),
            sa.Column("rev", sa.BigInteger(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
            sa.Column("unit_cost", sa.Numeric(12, 4), nullable=True),
            sa.Column("total_cost", sa.Numeric(14, 2), nullable=True),
            sa.Column("created_at", sa.DateTime(timezone=True), nullable=True),
            sa.Column("receipt_photo_id", sa.Uuid(), nullable=True),
            sa.ForeignKeyConstraint(
                ["receipt_photo_id"], ["photos.id"], name="fk_stock_moves_receipt_photo", ondelete="SET NULL"
            ),
        )
        _index(bind, "stock_moves", "ix_stock_moves_rev", ["rev"])
        _index(bind, "stock_moves", "ix_stock_moves_item", ["item_asset_id"])
        _rev_trigger(bind, "stock_moves")
        return
    for column in (
        sa.Column("unit_cost", sa.Numeric(12, 4), nullable=True),
        sa.Column("total_cost", sa.Numeric(14, 2), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("receipt_photo_id", sa.Uuid(), nullable=True),
    ):
        _add_column(bind, "stock_moves", column)
    _fk(
        bind, "stock_moves", "fk_stock_moves_receipt_photo", ["receipt_photo_id"],
        "photos", ["id"], "SET NULL",
    )
    _index(bind, "stock_moves", "ix_stock_moves_rev", ["rev"])
    _index(bind, "stock_moves", "ix_stock_moves_item", ["item_asset_id"])
    _rev_trigger(bind, "stock_moves")


def _adopt_existing(bind) -> None:
    """Bring a table made by an older extension migration up to the final shape."""
    if _has_table(bind, "harvest_credits") and "source_asset_ids" not in _columns(bind, "harvest_credits"):
        _add_column(bind, "harvest_credits", sa.Column("source_asset_ids", postgresql.JSONB(), nullable=False, server_default="[]"))
        # Fill from the old single asset so ext0019's guarded backfill is not skipped
        # and every harvest keeps the item it came from.
        bind.execute(sa.text(
            "UPDATE harvest_credits SET source_asset_ids = to_jsonb(ARRAY[asset_id::text]) "
            "WHERE asset_id IS NOT NULL"
        ))
    _add_column(bind, "harvest_credits", sa.Column("disposition", sa.String(16), nullable=True))
    _add_column(bind, "harvest_credits", sa.Column("disposition_note", sa.Text(), nullable=True))
    _add_column(bind, "harvest_credits", sa.Column("disposition_by", sa.Uuid(), nullable=True))
    _add_column(bind, "harvest_credits", sa.Column("disposition_at", sa.DateTime(timezone=True), nullable=True))
    _add_column(bind, "sales", sa.Column("receipt_photo_id", sa.Uuid(), nullable=True))

    _index(bind, "harvest_credits", "ix_harvest_credits_day", ["day"])
    _index(bind, "harvest_credits", "ix_harvest_credits_asset", ["asset_id"])
    _index(bind, "sales", "ix_sales_harvest", ["harvest_id"])
    _index(bind, "sales", "ix_sales_day", ["day"])
    _index(bind, "treatment_holds", "ix_treatment_holds_asset", ["asset_id"])
    _index(bind, "treatment_holds", "ix_treatment_holds_asset_active", ["asset_id", "released_at"])
    _index(bind, "weigh_samples", "ix_weigh_samples_asset_day", ["asset_id", "day"])

    _check(bind, "harvest_credits", "ck_harvest_credits_quantity", "quantity > 0")
    _check(bind, "harvest_credits", "ck_harvest_credits_disposition", "disposition IS NULL OR disposition IN ('discarded','kept_apart')")
    _check(bind, "sales", "ck_sales_quantity", "quantity > 0")
    _check(bind, "sales", "ck_sales_unit_price", "unit_price >= 0")
    _check(bind, "weigh_samples", "ck_weigh_samples_count", "sample_count > 0")
    _check(bind, "weigh_samples", "ck_weigh_samples_total", "total_weight > 0")
    _check(bind, "weigh_samples", "ck_weigh_samples_unit", "unit <> ''")
    _check(bind, "treatment_holds", "ck_treatment_holds_product", "product_name <> ''")
    _check(bind, "treatment_holds", "ck_treatment_holds_reason", "reason <> ''")
    _check(bind, "treatment_holds", "ck_treatment_holds_output", "output_type <> ''")
    _check(bind, "treatment_holds", "ck_treatment_holds_source", "release_source <> ''")
    _check(bind, "treatment_holds", "ck_treatment_holds_release_range", "release_date IS NULL OR release_date >= treated_on")

    _fk(bind, "harvest_credits", "harvest_credits_asset_id_fkey", ["asset_id"], "assets", ["id"], "SET NULL")
    _fk(bind, "harvest_credits", "harvest_credits_log_id_fkey", ["log_id"], "logs", ["id"], "SET NULL")
    _fk(bind, "harvest_credits", "harvest_credits_created_by_fkey", ["created_by"], "users", ["id"], "SET NULL")
    _fk(bind, "harvest_credits", "harvest_credits_disposition_by_fkey", ["disposition_by"], "users", ["id"], "SET NULL")
    _fk(bind, "sales", "sales_harvest_id_fkey", ["harvest_id"], "harvest_credits", ["id"], "CASCADE")
    _fk(bind, "sales", "sales_created_by_fkey", ["created_by"], "users", ["id"], "SET NULL")
    _fk(bind, "sales", "fk_sales_receipt_photo", ["receipt_photo_id"], "photos", ["id"], "SET NULL")
    _fk(bind, "treatment_holds", "treatment_holds_asset_id_fkey", ["asset_id"], "assets", ["id"], "CASCADE")
    _fk(bind, "treatment_holds", "treatment_holds_created_by_fkey", ["created_by"], "users", ["id"], "SET NULL")
    _fk(bind, "treatment_holds", "treatment_holds_released_by_fkey", ["released_by"], "users", ["id"], "SET NULL")
    _fk(bind, "weigh_samples", "weigh_samples_asset_id_fkey", ["asset_id"], "assets", ["id"], "CASCADE")
    _fk(bind, "weigh_samples", "weigh_samples_created_by_fkey", ["created_by"], "users", ["id"], "SET NULL")


def upgrade() -> None:
    bind = op.get_bind()
    _create_treatment_holds(bind)
    _create_weigh_samples(bind)
    _create_harvest_credits(bind)
    _create_sales(bind)
    _adopt_stock_moves(bind)
    _adopt_existing(bind)


DOWNGRADE_ORDER = (
    "sales", "harvest_credits",
    "weigh_samples", "treatment_holds", "stock_moves",
)


def downgrade() -> None:
    """Drop the five tables only when no extension is installed and all are empty.

    Never drop a farmer's records, and never remove tables the extension
    still uses. Anything unexpected stops the downgrade before it changes
    anything, with a clear message.
    """
    bind = op.get_bind()
    if _has_table(bind, "alembic_version_ext"):
        raise RuntimeError(
            "cannot downgrade core 0009 while an extension is installed; nothing was changed"
        )
    present = [t for t in DOWNGRADE_ORDER if _has_table(bind, t)]
    for table in present:
        count = bind.execute(sa.text(f'SELECT count(*) FROM "{table}"')).scalar_one()
        if count:
            raise RuntimeError(
                f"cannot downgrade core 0009: {table} has {count} row(s); nothing was changed"
            )
    for table in present:
        op.drop_table(table)
