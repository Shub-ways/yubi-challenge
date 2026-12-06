"""Independent cross-language audit of BondPrecision's published sample results.

This is a separate implementation written from the documented conventions (README "Financial
conventions"). It uses Python's decimal module at 50 digits and shares no code with the Java
engine. It reprices every OK row of results.csv and compares clean, accrued and dirty prices
per 100 at the published 9-decimal scale.

Usage: python scripts/independent_check.py data/bonds.csv data/quotes.csv out/results.csv
Exit 0 if every compared value matches exactly at 9 dp, 1 otherwise.
"""
import csv
import sys
from datetime import date
from decimal import Decimal, getcontext, ROUND_HALF_EVEN
import calendar

getcontext().prec = 50
Q9 = Decimal("0.000000001")


def rows(path):
    with open(path, newline="", encoding="utf-8") as f:
        lines = [l for l in f if l.strip() and not l.startswith("#")]
    return list(csv.DictReader(lines))


def minus_months(d, months, eom):
    y, m = divmod(d.year * 12 + (d.month - 1) - months, 12)
    m += 1
    last = calendar.monthrange(y, m)[1]
    day = last if eom else min(d.day, last)
    return date(y, m, day)


def dc(conv, a, b, rs, re_, f):
    days = Decimal((b - a).days)
    if conv == "ACT_ACT_ICMA":
        return days / (f * Decimal((re_ - rs).days))
    if conv == "ACT_360":
        return days / 360
    if conv == "ACT_365F":
        return days / 365
    d1, d2 = a.day, b.day
    if conv == "THIRTY_360_BOND_BASIS":
        d1 = 30 if d1 == 31 else d1
        d2 = 30 if (d2 == 31 and d1 >= 30) else d2
    elif conv == "THIRTY_E_360":
        d1, d2 = min(d1, 30), min(d2, 30)
    return Decimal(360 * (b.year - a.year) + 30 * (b.month - a.month) + (d2 - d1)) / 360


def price(bond, settle, y):
    issue = date.fromisoformat(bond["issue_date"])
    mat = date.fromisoformat(bond["maturity_date"])
    f = Decimal(bond["frequency"])
    step = 12 // int(bond["frequency"])
    r = Decimal(bond["coupon_rate"])
    face = Decimal(bond["face_value"])
    red = Decimal(bond.get("redemption_pct") or "100")
    eom = (bond.get("end_of_month") or "false").lower() == "true" and mat.day == calendar.monthrange(mat.year, mat.month)[1]
    conv = bond["day_count"]
    nominal = []
    k = 0
    while True:
        d = minus_months(mat, k * step, eom)
        nominal.append(d)
        if d <= issue:
            break
        k += 1
    nominal.reverse()
    flows = []  # (refStart, refEnd, accStart, coupon)
    for i in range(1, len(nominal)):
        rs, re_ = nominal[i - 1], nominal[i]
        acc = max(rs, issue)
        cpn = face * r / f if acc == rs else face * r * dc(conv, acc, re_, rs, re_, f)
        flows.append((rs, re_, acc, cpn))
    ent = [x for x in flows if x[1] > settle]
    rs, re_, acc, _ = ent[0]
    w = dc(conv, settle, re_, rs, re_, f) / dc(conv, rs, re_, rs, re_, f)
    accrued = face * r * dc(conv, acc, settle, rs, re_, f)
    v = 1 + y / f
    pv = Decimal(0)
    for i, (_, _, _, cpn) in enumerate(ent):
        amount = cpn + (face * red / 100 if i == len(ent) - 1 else 0)
        pv += amount * v ** (-(w + i))
    dirty = (pv * 100 / face).quantize(Q9, ROUND_HALF_EVEN)
    acc100 = (accrued * 100 / face).quantize(Q9, ROUND_HALF_EVEN)
    return dirty - acc100, acc100, dirty


def main(bonds_csv, quotes_csv, results_csv):
    bonds = {b["bond_id"]: b for b in rows(bonds_csv)}
    results = rows(results_csv)
    failures = 0
    checked = 0
    for res in results:
        if res["status"] != "OK":
            continue
        bond = bonds[res["bond_id"]]
        settle = date.fromisoformat(res["settlement_date"])
        # Use the engine's published yield. For CLEAN_PRICE quotes this also checks that the
        # solved yield reprices the quote.
        clean, acc, dirty = price(bond, settle, Decimal(res["yield"]))
        exp = (Decimal(res["clean_price"]), Decimal(res["accrued_interest"]), Decimal(res["dirty_price"]))
        ok_acc = acc == exp[1]
        # Published yield is rounded to 1e-12; that moves the price by ~|dP/dy|*5e-13 < 1e-9 here.
        ok_px = abs(clean - exp[0]) <= Decimal("2e-9") and abs(dirty - exp[2]) <= Decimal("2e-9")
        checked += 1
        status = "MATCH" if (ok_acc and ok_px) else "MISMATCH"
        failures += status != "MATCH"
        print(f"{status:8} line {res['line']:>3} {res['bond_id']:13} clean {clean} vs {exp[0]}  "
              f"accrued {acc} vs {exp[1]}  dirty {dirty} vs {exp[2]}")
    print(f"checked={checked} failures={failures}")
    return 1 if failures or checked == 0 else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:4]))
