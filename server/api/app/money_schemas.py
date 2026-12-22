"""Response models for the money dashboard (additive endpoint).

Kept out of app/schemas.py so the dashboard can grow without touching the
existing overview/profit models.
"""

import uuid
from datetime import date
from decimal import Decimal
from typing import Literal

from pydantic import BaseModel, Field

ZERO = Decimal("0")


class AmountsOut(BaseModel):
    in_: Decimal = Field(default=ZERO, alias="in")
    out: Decimal = Field(default=ZERO)
    net: Decimal = Field(default=ZERO)


class MoneySummaryOut(BaseModel):
    today: date
    cash_on_hand: Decimal
    opening_balance: Decimal
    this_week: AmountsOut
    this_month: AmountsOut
    last_month: AmountsOut
    forecast_eom: Decimal
    month_key: str
    last_month_key: str


class ForecastItemOut(BaseModel):
    id: uuid.UUID
    day: date
    direction: str
    amount: Decimal
    category: str
    note: str | None = None
    enterprise: str | None = None


class ForecastWindowOut(BaseModel):
    key: Literal["1d", "7d", "30d", "90d"]
    days: int
    start: date
    end: date
    opening_cash: Decimal
    planned_in: Decimal
    planned_out: Decimal
    needed: Decimal
    projected_balance: Decimal
    shortfall: Decimal
    first_short_date: date | None = None
    max_shortfall: Decimal = ZERO
    items: list[ForecastItemOut]


class MonthRowOut(BaseModel):
    month: str
    in_: Decimal = Field(default=ZERO, alias="in")
    out: Decimal = Field(default=ZERO)
    net: Decimal = Field(default=ZERO)


class ChangeOut(BaseModel):
    diff: Decimal = Field(default=ZERO)
    pct: Decimal | None = None


class GroupRowOut(BaseModel):
    key: str
    label: str
    this_month: AmountsOut
    last_month: AmountsOut
    six_month_avg: AmountsOut
    out_vs_last: ChangeOut
    out_vs_avg: ChangeOut
    in_vs_last: ChangeOut
    in_vs_avg: ChangeOut


class MoneyInsightOut(BaseModel):
    kind: Literal["spend_up", "spend_down", "income", "shortfall", "info"]
    en: str
    th: str
    amount: Decimal | None = None
    diff: Decimal | None = None
    pct: Decimal | None = None
    group: str | None = None
    window: str | None = None


class MoneyDashboardOut(BaseModel):
    group_by: str
    summary: MoneySummaryOut
    forecast: list[ForecastWindowOut]
    monthly: list[MonthRowOut]
    by_group: list[GroupRowOut]
    insights: list[MoneyInsightOut]
