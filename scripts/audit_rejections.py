"""Audit of rejected rows against the documented validation policy.

For every row in results.csv this script re-derives, independently of the Java engine:
  * AMBIGUOUS_SETTLEMENT: some coupon has a nominal date different from its adjusted payment date
    (weekends plus the holiday file), and either nominal < settle < payment, or
    payment <= settle < nominal.
  * PRICE_NOT_ATTAINABLE: the quote is CLEAN_PRICE and the target lies outside the price range of
    the documented solver domain, [price(y = 10), price(1 + y/f = 0.1)].
It also checks the converse: no OK row lies in an ambiguous window.

Usage: python scripts/audit_rejections.py bonds.csv quotes.csv holidays.csv results.csv
"""
import csv
import sys
from datetime import date, timedelta
from decimal import Decimal

sys.path.insert(0, __file__.rsplit("scripts", 1)[0] + "scripts")
from independent_check import rows, minus_months, price  # noqa: E402
import calendar  # noqa: E402


def adjust(d, bdc, holidays):
    def bd(x):
        return x.weekday() < 5 and x not in holidays

    def roll(x, step):
        while not bd(x):
            x += timedelta(days=step)
        return x

    if bdc == "UNADJUSTED":
        return d
    if bdc == "FOLLOWING":
        return roll(d, 1)
    if bdc == "PRECEDING":
        return roll(d, -1)
    f = roll(d, 1)
    return f if f.month == d.month else roll(d, -1)


def ambiguous(bond, settle, holidays):
    issue = date.fromisoformat(bond["issue_date"])
    mat = date.fromisoformat(bond["maturity_date"])
    step = 12 // int(bond["frequency"])
    eom = bond["end_of_month"].lower() == "true" and mat.day == calendar.monthrange(mat.year, mat.month)[1]
    k = 0
    while True:
        n = minus_months(mat, k * step, eom)
        if n <= issue:
            return False
        p = adjust(n, bond["business_day_convention"], holidays)
        if (n < settle < p) or (p <= settle < n):
            return True
        k += 1


def main(bonds_csv, quotes_csv, holidays_csv, results_csv):
    bonds = {b["bond_id"]: b for b in rows(bonds_csv)}
    quotes = rows(quotes_csv)
    holidays = {date.fromisoformat(r["date"]) for r in rows(holidays_csv)}
    results = rows(results_csv)
    assert len(quotes) == len(results), "row count mismatch"
    bad = 0
    counts = {}
    for q, r in zip(quotes, results):
        b = bonds[q["bond_id"]]
        s = date.fromisoformat(q["settlement_date"])
        amb = ambiguous(b, s, holidays)
        code = r["error_code"] if r["status"] == "REJECTED" else "OK"
        counts[code] = counts.get(code, 0) + 1
        if code == "OK":
            ok = not amb
        elif code == "AMBIGUOUS_SETTLEMENT":
            ok = amb
        elif code == "PRICE_NOT_ATTAINABLE":
            f = Decimal(b["frequency"])
            target = Decimal(q["quote_value"])
            lo_clean = price(b, s, Decimal(10))[0]                  # cheapest attainable
            hi_clean = price(b, s, f * Decimal("-0.9"))[0]          # dearest attainable
            ok = q["quote_type"] == "CLEAN_PRICE" and not amb and not (lo_clean <= target <= hi_clean)
        else:
            ok = False
        if not ok:
            bad += 1
            print("INCONSISTENT", r["line"], q["bond_id"], code)
    print("rows by outcome:", dict(sorted(counts.items())))
    print(f"total={len(results)} inconsistent={bad}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:5]))
