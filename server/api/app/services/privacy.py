"""Role privacy helpers (M1C F5/A12).

Workers (any signed-in role that is not a manager/owner) never receive money,
buyer or contact fields from logs, items, search, sync, live events or receipt
photos. Managers and owners get the full record.
"""

from __future__ import annotations

import copy
import re
from typing import Any

from ..extensions import hooks
from .money_format import CURRENCY_CODE, CURRENCY_SYMBOL

# Keys are matched by whole word / exact key, never by raw substring: "feedType"
# must not match "fee" and "elevation" or "private" must not match "vat".
_SENSITIVE_TOKENS = frozenset({
    "amount", "price", "cost", "money", "cash", "thb", "paid", "payment", "payout",
    "payee", "payroll", "payrate", "paytype", "salary", "wage", "income", "expense",
    "revenue", "profit", "buyer", "customer", "client", "phone", "mobile", "telephone",
    "contact", "email", "address", "supplier", "vendor", "seller", "receipt", "invoice",
    "bank", "tax", "vat", "fee", "fees", "balance", "credit", "debit", "refund",
    "discount", "debt", "loan", "payslip",
    # Thai field names commonly typed in item details (workers must not see these)
    "ราคา", "ต้นทุน", "เงิน", "ค่าจ้าง", "เงินเดือน", "รายได้", "รายจ่าย", "กำไร",
    "ผู้ขาย", "ผู้ซื้อ", "ลูกค้า", "เบอร์โทร", "โทรศัพท์", "ที่อยู่", "บัญชี", "หนี้", "เครดิต",
})
_EXACT_TOKENS = frozenset({"pay", "tel", "iban"})
# Joined lowercase keys (no separator/camel boundary) such as "unitcost" or
# "saleprice" still carry a whole sensitive word at the end; keep short-token
# joined forms exact-only so "feed"/"syntax" style normal words never match.
_JOINED_TOKENS = frozenset({"amountthb", "salethb", "pricethb", "costthb"})
_SUFFIX_TOKENS = frozenset(t for t in _SENSITIVE_TOKENS if len(t) >= 4)
_WORD_RE = re.compile(r"[A-Z]+(?=[A-Z][a-z]|\d|$)|[A-Z]?[a-z]+|\d+")


def _norm_key(key: Any) -> str:
    # Keep Thai letters so Thai detail keys can be checked against Thai tokens.
    return re.sub(r"[^a-z0-9\u0e00-\u0e7f]", "", str(key).lower())


def _key_parts(key: Any) -> list[str]:
    parts: list[str] = []
    for chunk in re.split(r"[^A-Za-z0-9]+", str(key)):
        if chunk:
            parts.extend(m.group(0).lower() for m in _WORD_RE.finditer(chunk))
    return parts


def is_sensitive_key(key: Any) -> bool:
    if key is None:
        return False
    norm = _norm_key(key)
    if norm in _SENSITIVE_TOKENS or norm in _EXACT_TOKENS or norm in _JOINED_TOKENS:
        return True
    if any(norm.endswith(token) for token in _SUFFIX_TOKENS):
        return True
    return any(part in _SENSITIVE_TOKENS or part in _EXACT_TOKENS for part in _key_parts(key))


def is_restricted(user: Any) -> bool:
    """True for workers and any non-manager role. Device/board tokens authenticate
    as their owning user; board payloads are already built from safe fields."""
    if user is None:
        return True
    return not hooks.can_manage(getattr(user, "role", None))


# Quantities whose unit is a currency carry a sale price. Workers must not receive
# them even though their keys ("value", "unit", "label") are not sensitive names.
_CURRENCY_UNITS = frozenset({
    CURRENCY_CODE, "USD", "EUR", "GBP", "JPY", "CNY", "LAK", "MMK", "KHR", "VND", "SGD", "AUD", CURRENCY_SYMBOL, "$",
})


class _Drop:
    pass


_DROP = _Drop()


def _is_money_quantity(value: Any) -> bool:
    if not isinstance(value, dict):
        return False
    unit = str(value.get("unit", "")).strip().upper()
    return unit in _CURRENCY_UNITS and ("value" in value or "amount" in value)


def _redact(value: Any) -> Any:
    if isinstance(value, dict):
        if _is_money_quantity(value):
            return _DROP
        out = {}
        for key, item in value.items():
            if is_sensitive_key(key):
                continue
            cleaned = _redact(item)
            if cleaned is not _DROP:
                out[key] = cleaned
        return out
    if isinstance(value, list):
        items = []
        for item in value:
            cleaned = _redact(item)
            if cleaned is not _DROP:
                items.append(cleaned)
        return items
    if isinstance(value, tuple):
        return tuple(item for item in (_redact(x) for x in value) if item is not _DROP)
    return value


def redact_value(value: Any) -> Any:
    """Recursively remove money, buyer, contact keys and currency quantities."""
    cleaned = _redact(value)
    return {} if cleaned is _DROP else cleaned


def _has_hidden_payload(value: Any) -> bool:
    if isinstance(value, dict):
        if _is_money_quantity(value):
            return True
        return any(is_sensitive_key(k) or _has_hidden_payload(v) for k, v in value.items())
    if isinstance(value, list):
        return any(_has_hidden_payload(v) for v in value)
    return False


def _is_hidden_only(value: Any) -> bool:
    return isinstance(value, dict) and _is_money_quantity(value)


def merge_for_restricted(existing: Any, incoming: Any) -> Any:
    """Overlay a restricted user's write on stored details without losing hidden data.

    A worker (or worker device) only ever saw the redacted record. Replacing the
    stored value wholesale would erase keys we hid (purchase price, supplier,
    unit cost, currency quantities). Existing values are kept; incoming visible values
    win; incoming sensitive keys are ignored. Visible keys omitted from a partial
    worker write are also kept, because the worker cannot tell they were omitted.
    """
    if isinstance(existing, dict) and isinstance(incoming, dict):
        out = copy.deepcopy(existing)
        for key, value in incoming.items():
            if is_sensitive_key(key):
                continue
            if key in out:
                out[key] = merge_for_restricted(out[key], value)
            else:
                cleaned = _redact(value)
                if cleaned is not _DROP:
                    out[key] = cleaned
        return out
    if isinstance(existing, list) and isinstance(incoming, list):
        # Keep stored items (including fully hidden entries such as currency
        # quantities), and overlay incoming visible items by id when present,
        # otherwise by position among the visible stored items. This avoids
        # duplicating a line whose price was hidden while its quantity changed.
        out = copy.deepcopy(existing)
        visible_idx = [i for i, item in enumerate(existing) if not _is_hidden_only(item)]
        by_id = {
            str(item["id"]): i for i, item in enumerate(existing)
            if isinstance(item, dict) and "id" in item and not _is_hidden_only(item)
        }
        for pos, item in enumerate(incoming):
            cleaned = _redact(item)
            if cleaned is _DROP:
                continue
            idx = None
            if isinstance(item, dict) and "id" in item and str(item["id"]) in by_id:
                idx = by_id[str(item["id"])]
            elif pos < len(visible_idx):
                idx = visible_idx[pos]
            if idx is None:
                out.append(cleaned)
            elif isinstance(out[idx], dict) and isinstance(item, dict):
                out[idx] = merge_for_restricted(out[idx], item)
            else:
                out[idx] = cleaned
        return out
    if isinstance(existing, (dict, list)):
        # A worker write that sends None/scalar for a stored container (e.g.
        # {"inventory": None}) must not wipe hidden fields inside it.
        return copy.deepcopy(existing)
    cleaned = _redact(incoming)
    return None if cleaned is _DROP else cleaned
