from dataclasses import replace
import unittest
from guardian.attestation_policy import AttestationTicket, VerifiedAttestation, require_verified, PACKAGE, SIGNER


class AttestationPolicyTests(unittest.TestCase):
    ticket = AttestationTicket(b'x'*32,'a'*32,'user_Test','sess_Test',10000,10120)
    evidence = VerifiedAttestation(b'x'*32,'b'*64,PACKAGE,(SIGNER,), 'TRUSTED_ENVIRONMENT','TRUSTED_ENVIRONMENT','VERIFIED',True,10030,10000)

    def check(self, ticket=None, evidence=None, **changes):
        args = dict(account='a'*32,subject='user_Test',session='sess_Test',proof_key_sha256='b'*64,now=10040)
        args.update(changes)
        return require_verified(ticket or self.ticket,evidence or self.evidence,**args)

    def reject(self, **changes):
        with self.assertRaisesRegex(PermissionError,'^Hardware enrollment evidence rejected$'):
            self.check(**changes)

    def test_tee(self): self.assertEqual(self.check(),'b'*64)
    def test_strongbox(self): self.check(evidence=replace(self.evidence,attestation_level='STRONGBOX',key_level='STRONGBOX'))
    def test_other_account(self): self.reject(account='c'*32)
    def test_other_subject(self): self.reject(subject='user_Other')
    def test_other_session(self): self.reject(session='sess_Other')
    def test_expired(self): self.reject(now=10120)
    def test_future_ticket(self): self.reject(ticket=replace(self.ticket,issued_at=10050))
    def test_overlong_ticket(self): self.reject(ticket=replace(self.ticket,expires_at=11000))
    def test_challenge_mismatch(self): self.reject(evidence=replace(self.evidence,challenge=b'y'*32))
    def test_wrong_challenge_length(self): self.reject(ticket=replace(self.ticket,challenge=b'x'))
    def test_wrong_proof_key(self): self.reject(proof_key_sha256='c'*64)
    def test_wrong_package(self): self.reject(evidence=replace(self.evidence,package='other.app'))
    def test_wrong_signer(self): self.reject(evidence=replace(self.evidence,signer_sha256=('c'*64,)))
    def test_extra_signer(self): self.reject(evidence=replace(self.evidence,signer_sha256=(SIGNER,'c'*64)))
    def test_software_attestation(self): self.reject(evidence=replace(self.evidence,attestation_level='SOFTWARE'))
    def test_software_key(self): self.reject(evidence=replace(self.evidence,key_level='SOFTWARE'))
    def test_unverified_boot(self): self.reject(evidence=replace(self.evidence,boot_state='UNVERIFIED'))
    def test_unlocked(self): self.reject(evidence=replace(self.evidence,device_locked=False))
    def test_stale_revocations(self): self.reject(evidence=replace(self.evidence,revocations_checked_at=6000))
    def test_future_revocations(self): self.reject(evidence=replace(self.evidence,revocations_checked_at=10031))
    def test_stale_evidence(self): self.reject(evidence=replace(self.evidence,verified_at=9999))
    def test_future_evidence(self): self.reject(evidence=replace(self.evidence,verified_at=10041))
    def test_client_dict_is_not_evidence(self): self.reject(evidence={'verified':True})
