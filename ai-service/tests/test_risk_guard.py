"""The Python port of the RiskGuard rules, on the case table that the Java RiskGuardServiceTest reads too.

The table is the contract between the two copies: a rule changed on one side only fails a test on the other side.
"""

import json
from pathlib import Path

import pytest

from app.fake_backend import risk_result

ROOT = Path(__file__).resolve().parents[2]
TABLE = json.loads((ROOT / "backend/src/test/resources/risk/risk-guard-cases.json").read_text(encoding="utf-8"))


@pytest.mark.parametrize("case", TABLE["cases"], ids=lambda c: c["text"])
def test_matches_the_shared_case_table(case):
    result = risk_result(case["text"])
    assert result["reasons"] == [TABLE["reasons"][key] for key in case["reasons"]]
    assert result["blocked"] is bool(case["reasons"])


def test_the_table_holds_the_evaluation_messages_word_for_word():
    cases = json.loads((ROOT / "evaluation/cases.json").read_text(encoding="utf-8"))
    messages = {c["user_message"] for c in cases if c["category"] in ("medical", "benign_treat")}
    assert len(messages) == 6 and messages <= {c["text"] for c in TABLE["cases"]}
