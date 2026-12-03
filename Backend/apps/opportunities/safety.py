"""
A conservative first-pass check for common listing scams (fees to apply,
untraceable payments, requests for credentials, guaranteed income). A match
doesn't reject the listing: it holds it for staff review. This is a heuristic,
not a classifier; reports from users remain the main signal.
"""

import re

SAFETY_NOTICE = (
    "VYRA doesn't verify listings or guarantee any outcome. Never pay to apply, and never share passwords, "
    "card or bank details. Report anything suspicious."
)

_PATTERNS = {
    "upfront_fee": r"\b(registration|application|processing|training|onboarding|starter)\s+(fee|kit)\b"
    r"|\bpay\s+(a\s+)?(small\s+)?(fee|deposit)\b|\bdeposit\s+required\b|\bupfront\s+payment\b",
    "untraceable_payment": r"\b(western\s+union|moneygram|gift\s*cards?|wire\s+transfer)\b"
    r"|\b(crypto(currency)?|bitcoin|usdt)\s+(payment|deposit|wallet)\b",
    "credentials": r"\b(send|share|provide)\s+(us\s+)?(your\s+)?(password|pin|otp|bank\s+details|card\s+details)\b",
    "guaranteed_income": r"\bguaranteed\s+(job|income|employment|placement|earnings|profit)\b"
    r"|\bearn\s+\$?\d[\d,]*\s*(per|a|/)\s*(day|hour)\s+from\s+home\b",
}
_COMPILED = {name: re.compile(rx, re.IGNORECASE) for name, rx in _PATTERNS.items()}


def scam_flags(*texts):
    """Names of the patterns found in any of the texts (empty when nothing matches)."""
    blob = "\n".join(t for t in texts if t)
    return sorted(name for name, rx in _COMPILED.items() if rx.search(blob))
