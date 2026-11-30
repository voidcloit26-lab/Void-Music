"""Offline crypto settlement policy; no payment provider, HTTP or live grants.

Evidence must come exclusively from an authenticated server-side provider
adapter. Neither a client TXID nor this policy alone proves settlement.
Only exact, single-output payments are supported; exceptions need review.
"""
from dataclasses import dataclass
import re


class SettlementDenied(ValueError):
    pass


def _text(value, pattern):
    return isinstance(value, str) and re.fullmatch(pattern, value) is not None


def _integer(value, low, high):
    return type(value) is int and low <= value <= high


@dataclass(frozen=True)
class Quote:
    invoice: str
    account: str
    provider: str
    network: str
    asset: str
    recipient: str
    usd_cents: int
    atomic_units: int
    issued_at: int
    expires_at: int
    min_confirmations: int


@dataclass(frozen=True)
class Evidence:
    invoice: str
    provider: str
    network: str
    asset: str
    recipient: str
    atomic_units: int
    txid: str
    output_index: int
    received_at: int
    observed_at: int
    confirmations: int
    state: str


@dataclass(frozen=True)
class Settlement:
    invoice: str
    account: str
    usd_cents: int
    network: str
    txid: str
    output_index: int

    @property
    def unique_output(self):
        return (self.network, self.txid, self.output_index)


def validate_settlement(quote, evidence, now):
    """Return a candidate, not a membership grant. Caller must atomically
    consume both the invoice and unique output, recheck membership and audit.
    Quotes are immutable server records, not values supplied by a purchaser.
    """
    if type(quote) is not Quote or type(evidence) is not Evidence:
        raise SettlementDenied('invalid settlement context')
    if not (_text(quote.invoice, r'[a-f0-9]{32}')
            and _text(quote.account, r'[a-f0-9]{32}')
            and _text(quote.provider, r'[a-z0-9-]{2,32}')
            and _text(quote.network, r'[a-z0-9-]{2,32}')
            and _text(quote.asset, r'[A-Z0-9]{2,16}')
            and _text(quote.recipient, r'[A-Za-z0-9:_-]{8,128}')
            and _integer(quote.usd_cents, 1, 1_000_000)
            and _integer(quote.atomic_units, 1, 2**63-1)
            and _integer(now, 1, 2**63-1)
            and _integer(quote.issued_at, 1, now)
            and _integer(quote.expires_at, quote.issued_at+1, quote.issued_at+3600)
            and _integer(quote.min_confirmations, 1, 1000)):
        raise SettlementDenied('invalid quote')
    if not (evidence.invoice == quote.invoice and evidence.provider == quote.provider
            and evidence.network == quote.network and evidence.asset == quote.asset
            and evidence.recipient == quote.recipient
            and _integer(evidence.atomic_units, 1, 2**63-1)
            and evidence.atomic_units == quote.atomic_units
            and _text(evidence.txid, r'[a-f0-9]{64}')
            and _integer(evidence.output_index, 0, 2**31-1)
            and _integer(evidence.received_at, quote.issued_at, quote.expires_at-1)
            and _integer(evidence.observed_at, evidence.received_at, now)
            and now-evidence.observed_at <= 60
            and _integer(evidence.confirmations, quote.min_confirmations, 2**31-1)
            and evidence.state == 'confirmed'):
        raise SettlementDenied('payment not eligible for automatic settlement')
    return Settlement(quote.invoice, quote.account, quote.usd_cents,
                      quote.network, evidence.txid, evidence.output_index)
