import unittest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec, rsa
from guardian.production_identity import validate_identity


def pem(private):
    return private.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)


class ProductionIdentityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.old_clerk = pem(rsa.generate_private_key(public_exponent=65537, key_size=2048))
        cls.clerk = pem(rsa.generate_private_key(public_exponent=65537, key_size=2048))
        cls.old_lease, cls.old_release, cls.lease, cls.release = [pem(ec.generate_private_key(ec.SECP256R1())) for _ in range(4)]

    def check(self, **changes):
        args = dict(issuer='https://accounts.example.com', approved_issuer='https://accounts.example.com',
                    clerk_public=self.clerk, lease_public=self.lease, release_public=self.release,
                    staging_issuers=['https://test.example.com'], staging_clerk_keys=[self.old_clerk],
                    staging_signing_keys=[self.old_lease, self.old_release])
        args.update(changes)
        validate_identity(**args)

    def reject(self, **changes):
        with self.assertRaisesRegex(ValueError, '^Independent production identity trust required$'):
            self.check(**changes)

    def test_valid(self): self.check()
    def test_wrong_issuer(self): self.reject(issuer='https://other.example.com')
    def test_stage_issuer(self): self.reject(issuer='https://test.example.com', approved_issuer='https://test.example.com')
    def test_noncanonical_issuer(self):
        for value in ('http://accounts.example.com', 'https://accounts.example.com/', 'https://accounts.example.com?x=1', 'https://accounts.example.com:443', 'https://user@accounts.example.com'):
            with self.subTest(value=value): self.reject(issuer=value, approved_issuer=value)
    def test_empty_inventory(self):
        for name in ('staging_issuers', 'staging_clerk_keys', 'staging_signing_keys'):
            with self.subTest(name=name): self.reject(**{name: []})
    def test_reused_clerk_key(self): self.reject(clerk_public=self.old_clerk)
    def test_reused_signing_keys(self):
        for key in (self.old_lease, self.old_release):
            self.reject(lease_public=key)
            self.reject(release_public=key)
    def test_same_lease_release(self): self.reject(release_public=self.lease)
    def test_wrong_key_type(self):
        self.reject(clerk_public=self.lease)
        self.reject(lease_public=self.clerk)
    def test_wrong_curve(self): self.reject(release_public=pem(ec.generate_private_key(ec.SECP384R1())))
    def test_invalid_key(self): self.reject(clerk_public=b'not-a-key')
    def test_redaction(self): self.reject(clerk_public=b'secret fake material')
