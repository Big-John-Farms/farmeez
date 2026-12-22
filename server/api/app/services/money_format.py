"""G1/G2: money is THB everywhere and is always displayed one way, in whole baht:
฿1,250. The records keep the satang. The currency code lives in one constant so a
later currency can replace it without touching call sites."""

from decimal import Decimal, InvalidOperation, ROUND_HALF_UP

THB = "THB"
CURRENCY_CODE = THB
CURRENCY_SYMBOL = "฿"


def format_money(value) -> str:
    """Formats a THB amount for display: ฿1,250 (negative: -฿1,250)."""
    if value is None:
        value = 0
    try:
        amount = Decimal(str(value))
    except (InvalidOperation, ValueError):
        amount = Decimal(0)
    if not amount.is_finite():
        amount = Decimal(0)
    quantized = amount.quantize(Decimal("1"), rounding=ROUND_HALF_UP)
    sign = "-" if quantized < 0 else ""
    return f"{sign}{CURRENCY_SYMBOL}{int(abs(quantized)):,}"
