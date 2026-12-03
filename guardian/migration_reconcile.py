"""Read-only reconciliation of trusted, normalized migration manifests.

No database, authentication, or authorization operations. An equal manifest
is necessary but not sufficient evidence of a successful cutover.
"""
from dataclasses import dataclass
import re


@dataclass(frozen=True)
class AccountSnapshot:
    account: str
    kind: str | None
    state: str | None
    expiry: int | None
    library_revision: int | None
    library_digest: str | None
    history_digest: str


def _valid(row):
    if type(row) is not AccountSnapshot or not isinstance(row.account, str):
        return False
    if not re.fullmatch(r'[0-9a-f]{32}', row.account):
        return False
    if row.kind is None:
        if row.state is not None or row.expiry is not None:
            return False
    else:
        if row.kind not in ('annual', 'lifetime', 'trial', 'complimentary') or row.state not in ('enabled', 'suspended', 'revoked'):
            return False
        if row.kind == 'lifetime':
            if row.expiry is not None:
                return False
        elif type(row.expiry) is not int or not 1 <= row.expiry <= 253402300799:
            return False
    def digest(value):
        return isinstance(value, str) and re.fullmatch(r'[0-9a-f]{64}', value) is not None
    if row.library_revision is None:
        if row.library_digest is not None:
            return False
    elif type(row.library_revision) is not int or row.library_revision < 0 or not digest(row.library_digest):
        return False
    return digest(row.history_digest)


def _index(rows):
    result = {}
    for row in rows:
        if not _valid(row) or row.account in result:
            raise ValueError('Invalid or duplicate migration snapshot')
        result[row.account] = row
    return result


def reconcile(source, target):
    """Compare stable account records; report counts only, never identifiers.

    Caller must obtain consistent, authoritative snapshots and canonical hashes
    of the same data format. Credentials and external identity links are excluded;
    those require separate proof, rotation and uniqueness verification.
    """
    before, after = _index(source), _index(target)
    common = before.keys() & after.keys()
    report = dict(source=len(before), target=len(after), missing=len(before.keys()-after.keys()),
                  unexpected=len(after.keys()-before.keys()), membership=0, library=0, history=0)
    for account in common:
        a, b = before[account], after[account]
        report['membership'] += (a.kind, a.state, a.expiry) != (b.kind, b.state, b.expiry)
        report['library'] += (a.library_revision, a.library_digest) != (b.library_revision, b.library_digest)
        report['history'] += a.history_digest != b.history_digest
    report['matched'] = not any(report[k] for k in ('missing', 'unexpected', 'membership', 'library', 'history'))
    return report
