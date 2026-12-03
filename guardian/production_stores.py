"""Unmounted production account/business store candidates.

Do not deploy until identity, hardware attestation, release and legal gates pass.
"""
import re
import time
from guardian.external_identity_store import ExternalIdentityStore
from guardian.cloud_store import CloudStore
from guardian.business_store import BusinessStore
from guardian.production_identity import _issuer
from guardian.production_transactions import ProductionTransactions


def _pepper(value):
    if not isinstance(value, bytes) or not 32 <= len(value) <= 64:
        raise ValueError('Independent production store secret required')
    return value


class ProductionAccountStore(ProductionTransactions, ExternalIdentityStore, CloudStore):
    def __init__(self, database_url, pepper, *, issuer, approved_host, staging_hosts, clock=time.time, connector=None):
        _issuer(issuer)
        self.pepper, self.issuer, self.clock = _pepper(pepper), issuer, clock
        # No SQLite initialization, runtime DDL or staging connection.
        ProductionTransactions.__init__(self, database_url, service='account', approved_host=approved_host,
                                        staging_hosts=staging_hosts, connector=connector)


class ProductionBusinessStore(ProductionTransactions, BusinessStore):
    def __init__(self, database_url, pepper, *, approved_host, staging_hosts, owner_id,
                 verify_owner, verify_owner_read=None, clock=time.time, connector=None):
        if not isinstance(owner_id, str) or not re.fullmatch(r'[A-Za-z0-9_-]{1,128}', owner_id):
            raise ValueError('Independent production owner identity required')
        if not callable(verify_owner) or (verify_owner_read is not None and not callable(verify_owner_read)):
            raise ValueError('Independent production owner verifier required')
        self.pepper, self.clock = _pepper(pepper), clock
        self.owner_id, self.verify_owner, self.verify_owner_read = owner_id, verify_owner, verify_owner_read
        ProductionTransactions.__init__(self, database_url, service='business', approved_host=approved_host,
                                        staging_hosts=staging_hosts, connector=connector)
