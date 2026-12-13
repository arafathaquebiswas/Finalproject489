# ========================================================================
# MONEY (DECIMAL) START
# ========================================================================
"""Decimal money and quantity helpers.

Rounding policy (documented in docs/BUSINESS-RULES.md):
- Money is stored with 2 decimal places (BDT and paisa).
- Every money result is rounded once, half up, at the point it is stored or reported.
- Intermediate values (for example cost per unit) keep full Decimal precision.
- Floats are never used for money.
"""

from decimal import ROUND_HALF_UP, Decimal, InvalidOperation

from django.db import models

MONEY_PLACES = Decimal("0.01")
QTY_PLACES = Decimal("0.001")
ZERO = Decimal("0")


def to_decimal(value) -> Decimal:
    if isinstance(value, Decimal):
        return value
    if isinstance(value, bool) or value is None:
        raise ValueError(f"Not a number: {value!r}")
    if isinstance(value, int):
        return Decimal(value)
    text = str(value).strip().replace(",", "")
    if text == "":
        raise ValueError("Not a number: empty value")
    try:
        result = Decimal(text)
    except (InvalidOperation, ValueError) as exc:
        raise ValueError(f"Not a number: {value!r}") from exc
    if not result.is_finite():
        raise ValueError(f"Not a number: {value!r}")
    return result


def money(value) -> Decimal:
    """Round to 2 decimal places, half up."""
    return to_decimal(value).quantize(MONEY_PLACES, rounding=ROUND_HALF_UP)


def qty(value) -> Decimal:
    return to_decimal(value).quantize(QTY_PLACES, rounding=ROUND_HALF_UP)


def money_str(value) -> str | None:
    if value is None:
        return None
    return str(money(value))


def qty_str(value) -> str | None:
    if value is None:
        return None
    d = qty(value)
    return str(d.normalize()) if d != d.to_integral() else str(int(d))


def MoneyField(**kwargs):
    kwargs.setdefault("max_digits", 16)
    kwargs.setdefault("decimal_places", 2)
    kwargs.setdefault("default", ZERO)
    return models.DecimalField(**kwargs)


def QtyField(**kwargs):
    kwargs.setdefault("max_digits", 14)
    kwargs.setdefault("decimal_places", 3)
    return models.DecimalField(**kwargs)

# ========================================================================
# MONEY (DECIMAL) END
# ========================================================================
