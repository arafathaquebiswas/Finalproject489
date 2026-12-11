"""Demo sign-in list: development servers only, and only [DEV SEED] accounts."""
from rest_framework.test import APIClient

from .helpers import build_world

URL = "/api/v1/auth/demo-accounts/"
PASSWORD = "Correct-Horse-Battery-9"  # build_world's password for every user


def _label(*users):
    for u in users:
        u.display_name = f"{u.display_name} [DEV SEED]"
        u.save(update_fields=["display_name"])


def _credentials(tmp_path, *lines):
    path = tmp_path / "seed-credentials.txt"
    path.write_text("# header comment\n\n" + "\n".join(lines) + "\n", encoding="utf-8")
    return path


def test_hidden_unless_debug_and_demo_login_are_both_on(db, settings, tmp_path):
    build_world()
    settings.DEMO_CREDENTIALS_FILE = _credentials(tmp_path, f"boss {PASSWORD}")
    for debug, demo in ((False, False), (False, True), (True, False)):
        settings.DEBUG, settings.DEMO_LOGIN = debug, demo
        assert APIClient().get(URL).status_code == 404, (debug, demo)


def test_lists_only_seed_accounts_with_working_passwords(db, settings, tmp_path):
    w = build_world()
    w.company.name = "Test Group [DEV SEED]"
    w.company.save(update_fields=["name"])
    _label(w.boss, w.seller_a1, w.cust_both, w.verifier_a)
    settings.DEBUG, settings.DEMO_LOGIN = True, True
    settings.DEMO_CREDENTIALS_FILE = _credentials(
        tmp_path,
        f"cust_both     {PASSWORD}    # Customer",
        f"holder_b      {PASSWORD}    # not labelled: a real account must never be listed",
        f"seller_a1     {PASSWORD}    # Seller",
        "ghost         nope          # no such user",
        "malformed-line-without-password",
        f"verifier_a    {PASSWORD}",
        f"boss          {PASSWORD}    # Main Boss",
    )
    r = APIClient().get(URL)
    assert r.status_code == 200
    assert r["Cache-Control"] == "no-store"
    accounts = r.json()["accounts"]
    assert [a["username"] for a in accounts] == ["boss", "seller_a1", "verifier_a", "cust_both"]
    by_name = {a["username"]: a for a in accounts}
    assert (by_name["boss"]["role"], by_name["boss"]["scope"]) == ("Main Boss", "All businesses")
    assert (by_name["seller_a1"]["role"], by_name["seller_a1"]["scope"]) == ("Seller", "ALP")
    assert by_name["verifier_a"]["scope"] == "ALP (verifies hazard fixes)"
    assert (by_name["cust_both"]["role"], by_name["cust_both"]["scope"]) == ("Customer", "Northwind · buys from ALP, BRV")
    assert "[DEV SEED]" not in by_name["boss"]["name"]
    # The listed password really signs in.
    login = APIClient().post("/api/v1/auth/login/", {"username": "seller_a1", "password": by_name["seller_a1"]["password"]}, format="json")
    assert login.status_code == 200, login.content


def test_an_account_with_several_roles_says_which_business_goes_with_which(db, settings, tmp_path):
    from core.models import Membership, Role

    w = build_world()
    w.company.name = "Test Group [DEV SEED]"
    w.company.save(update_fields=["name"])
    _label(w.holder_a)
    Membership.objects.create(user=w.holder_a, business=w.a, role=Role.SELLER, granted_by=w.boss)
    settings.DEBUG, settings.DEMO_LOGIN = True, True
    settings.DEMO_CREDENTIALS_FILE = _credentials(tmp_path, f"holder_a {PASSWORD}")
    (a,) = APIClient().get(URL).json()["accounts"]
    assert a["role"] == "Business Holder + Seller"
    assert a["scope"] == "Business Holder in ALP (posts sheets); Seller in ALP"


def test_labelled_users_of_a_real_company_are_not_listed(db, settings, tmp_path):
    w = build_world()  # company name has no [DEV SEED] label
    _label(w.boss)
    settings.DEBUG, settings.DEMO_LOGIN = True, True
    settings.DEMO_CREDENTIALS_FILE = _credentials(tmp_path, f"boss {PASSWORD}")
    assert APIClient().get(URL).json()["accounts"] == []


def test_missing_credentials_file_gives_an_empty_list(db, settings, tmp_path):
    build_world()
    settings.DEBUG, settings.DEMO_LOGIN = True, True
    settings.DEMO_CREDENTIALS_FILE = tmp_path / "absent.txt"
    r = APIClient().get(URL)
    assert r.status_code == 200 and r.json()["accounts"] == []
