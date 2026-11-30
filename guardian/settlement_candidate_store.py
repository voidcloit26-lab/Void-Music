"""Experimental payment candidate ledger. No payments or membership grants.

The quote must be loaded from a trusted immutable server record and evidence
obtained from an authenticated provider. Network names must be canonicalized
by that adapter. Use only with a serialized transaction supplied by the store.
"""
from guardian.payment_settlement_policy import SettlementDenied, validate_settlement

DDL = """CREATE TABLE settlement_candidates_v1 (
    invoice TEXT PRIMARY KEY, account TEXT NOT NULL, usd_cents INTEGER NOT NULL,
    network TEXT NOT NULL, txid TEXT NOT NULL, output_index INTEGER NOT NULL,
    UNIQUE(network,txid,output_index)
);"""


def record_candidate(store, quote, evidence, *, authorize, clock):
    """Recheck account eligibility and reserve invoice/output atomically.

    Returns True for a new candidate, False for an identical prior candidate.
    Does not authorize or extend membership, or represent irreversible settlement.
    """
    with store.transaction() as db:
        candidate = validate_settlement(quote, evidence, int(clock()))
        if authorize(db, candidate.account) is not True:
            raise SettlementDenied('account not eligible')
        values = (candidate.invoice, candidate.account, candidate.usd_cents,
                  candidate.network, candidate.txid, candidate.output_index)
        prior = db.execute('SELECT invoice,account,usd_cents,network,txid,output_index '
                           'FROM settlement_candidates_v1 WHERE invoice=?',
                           (candidate.invoice,)).fetchone()
        if prior:
            if tuple(prior) == values:
                return False
            raise SettlementDenied('invoice already reserved')
        if db.execute('SELECT 1 FROM settlement_candidates_v1 WHERE network=? AND txid=? AND output_index=?',
                      candidate.unique_output).fetchone():
            raise SettlementDenied('output already reserved')
        db.execute('INSERT INTO settlement_candidates_v1 VALUES (?,?,?,?,?,?)', values)
        return True
