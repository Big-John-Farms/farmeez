"""M2.5 basics: core owns cash categories and cash entries.

Revision ID: 0005_m25_free_features
Revises: 0004_alert_handled
Create Date: 2026-12-20

Upgrade paths this migration supports without lost or doubled records:

* Hub without extensions (old schema): creates the two tables and seeds categories.
* existing Hub with an extension (extension alembic_version_ext at ext0007): adopts the
  existing tables in place; existing rows, rev values and the owner-edit flag
  stay untouched, categories are backfilled with ON CONFLICT DO NOTHING.
* extension added later: the core tables already exist when extension migrations run;
  ext0003/ext0007 detect them and do not recreate or duplicate anything.

Downgrade intentionally keeps the tables and rows: money records are user
data, and older core code simply ignores tables it does not use.
"""

from typing import Sequence, Union

import sqlalchemy as sa
from alembic import op

revision: str = "0005_m25_free_features"
down_revision: Union[str, Sequence[str], None] = "0004_alert_handled"
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

# TH-REVIEW: category names for a native speaker (same list as ext0003)
CATEGORIES = [
    ("seed", "Seed", "เมล็ดพันธุ์"),
    ("feed", "Feed", "อาหารสัตว์"),
    ("fertilizer", "Fertilizer", "ปุ๋ย"),
    ("fuel", "Fuel", "น้ำมันเชื้อเพลิง"),
    ("wages", "Wages", "ค่าจ้าง"),
    ("transport", "Transport", "ค่าขนส่ง"),
    ("repairs", "Repairs", "ค่าซ่อมแซม"),
    ("crop_sales", "Crop sales", "ขายพืชผล"),
    ("animal_sales", "Animal sales", "ขายสัตว์"),
    ("cash_count", "Cash count", "นับเงินสด"),
    ("other", "Other", "อื่นๆ"),
]


def _has_table(bind, name: str) -> bool:
    return sa.inspect(bind).has_table(name)


def _seed_categories(bind) -> None:
    for code, name_en, name_th in CATEGORIES:
        bind.execute(
            sa.text(
                "INSERT INTO categories (code, name_en, name_th) VALUES (:code, :en, :th) "
                "ON CONFLICT (code) DO NOTHING"
            ),
            {"code": code, "en": name_en, "th": name_th},
        )


def _ensure_entry_extras(bind) -> None:
    cols = {c["name"] for c in sa.inspect(bind).get_columns("cash_entries")}
    if "edited" not in cols:
        op.add_column(
            "cash_entries",
            sa.Column("edited", sa.Boolean(), nullable=False, server_default=sa.false()),
        )
    bind.execute(sa.text("CREATE INDEX IF NOT EXISTS ix_cash_entries_rev ON cash_entries (rev)"))
    bind.execute(sa.text("CREATE INDEX IF NOT EXISTS ix_cash_entries_day ON cash_entries (day)"))
    trigger = bind.execute(
        sa.text(
            "SELECT 1 FROM pg_trigger WHERE tgname = 'trg_cash_entries_rev' "
            "AND tgrelid = 'cash_entries'::regclass"
        )
    ).first()
    if trigger is None:
        op.execute(
            "CREATE TRIGGER trg_cash_entries_rev BEFORE INSERT OR UPDATE ON cash_entries "
            "FOR EACH ROW EXECUTE FUNCTION farmeez_bump_rev()"
        )


def upgrade() -> None:
    bind = op.get_bind()
    if not _has_table(bind, "categories"):
        op.create_table(
            "categories",
            sa.Column("code", sa.String(32), primary_key=True),
            sa.Column("name_en", sa.String(64), nullable=False),
            sa.Column("name_th", sa.String(64), nullable=False),
        )
    _seed_categories(bind)

    if not _has_table(bind, "cash_entries"):
        op.create_table(
            "cash_entries",
            sa.Column("id", sa.Uuid(), primary_key=True),
            sa.Column("day", sa.Date(), nullable=False),
            sa.Column("direction", sa.String(3), nullable=False),
            sa.Column("amount", sa.Numeric(12, 2), nullable=False),
            sa.Column("category", sa.String(32), sa.ForeignKey("categories.code"), nullable=False, server_default="other"),
            sa.Column("note", sa.Text(), nullable=True),
            sa.Column("photo_id", sa.Uuid(), sa.ForeignKey("photos.id", ondelete="SET NULL"), nullable=True),
            sa.Column("log_id", sa.Uuid(), sa.ForeignKey("logs.id", ondelete="SET NULL"), nullable=True),
            sa.Column("enterprise", sa.String(64), nullable=True),
            sa.Column("asset_id", sa.Uuid(), sa.ForeignKey("assets.id", ondelete="SET NULL"), nullable=True),
            sa.Column("created_by", sa.Uuid(), sa.ForeignKey("users.id", ondelete="SET NULL"), nullable=True),
            sa.Column("edited", sa.Boolean(), nullable=False, server_default=sa.false()),
            sa.Column("rev", sa.BigInteger(), nullable=False),
            sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
            sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
            sa.CheckConstraint("direction IN ('in','out')", name="ck_cash_entries_direction"),
            sa.CheckConstraint("amount > 0", name="ck_cash_entries_amount"),
        )
        bind.execute(sa.text("CREATE INDEX IF NOT EXISTS ix_cash_entries_rev ON cash_entries (rev)"))
        bind.execute(sa.text("CREATE INDEX IF NOT EXISTS ix_cash_entries_day ON cash_entries (day)"))
        op.execute(
            "CREATE TRIGGER trg_cash_entries_rev BEFORE INSERT OR UPDATE ON cash_entries "
            "FOR EACH ROW EXECUTE FUNCTION farmeez_bump_rev()"
        )
    else:
        _ensure_entry_extras(bind)


def downgrade() -> None:
    # Never drop a farmer's money records on a downgrade; older code ignores
    # these tables and a later upgrade picks them up again. Drop the rev trigger
    # only, so an older schema can still remove farmeez_bump_rev() cleanly.
    bind = op.get_bind()
    if _has_table(bind, "cash_entries"):
        op.execute("DROP TRIGGER IF EXISTS trg_cash_entries_rev ON cash_entries")
