import base64
import hashlib
import json
import unittest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec, rsa
from guardian.production_factory import read_configuration, validate_configuration, PRODUCTION_HOST, NONPRODUCTION_HOSTS, STAGE_LEASE


def rsa_pem():
    return base64.b64encode(rsa.generate_private_key(public_exponent=65537,key_size=2048).public_key().public_bytes(serialization.Encoding.PEM,serialization.PublicFormat.SubjectPublicKeyInfo)).decode()


def p256():
    return base64.urlsafe_b64encode(ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)).decode().rstrip('=')


class ProductionConfigurationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.old_rsa,cls.live_rsa=rsa_pem(),rsa_pem()
        cls.old_signing,cls.lease,cls.release=p256(),p256(),p256()

    def env(self,service='account'):
        role='guardian_v2_prod_runtime' if service=='account' else 'guardian_v2_prod_business'
        return {'VOID_PROD_ENABLED':'true','VOID_PROD_RELEASE_APPROVED':'true','VOID_PROD_EDGE_RATE_LIMIT_VERIFIED':'true',
                'VOID_PROD_DATABASE_HOST':PRODUCTION_HOST,'VOID_PROD_DATABASE_URL':f'postgresql://{role}:synthetic@{PRODUCTION_HOST}/void_guardian_v2_prod?sslmode=verify-full&channel_binding=require',
                'VOID_PROD_ACCOUNT_ORIGIN':'https://account.example.com','VOID_PROD_BUSINESS_ORIGIN':'https://owner.example.com',
                'VOID_PROD_CLERK_ISSUER':'https://clerk.example.com','VOID_PROD_APPROVED_CLERK_ISSUER':'https://clerk.example.com',
                'VOID_PROD_CLERK_RSA_PEM_B64':self.live_rsa,'VOID_PROD_CLERK_SECRET_KEY':'sk_live_synthetic_secret',
                'VOID_PROD_LEASE_PUBLIC_KEY':self.lease,'VOID_PROD_RELEASE_PUBLIC_KEY':self.release,
                'VOID_PROD_NONPROD_ISSUERS_JSON':'["https://old.example.com"]','VOID_PROD_NONPROD_CLERK_KEYS_JSON':json.dumps([self.old_rsa]),
                'VOID_PROD_NONPROD_SIGNING_KEYS_JSON':json.dumps([self.old_signing]),'VOID_PROD_PEPPER_HEX':'ab'*32,
                'VOID_PROD_NONPROD_PEPPER_HASHES_JSON':json.dumps([hashlib.sha256(b'old'*12).hexdigest()]),
                'VOID_PROD_AUTHORIZED_PARTIES_JSON':'[]','VOID_PROD_OWNER_IDENTITIES_JSON':'{"user_Test":"example@gmail.com"}'}

    def reject(self,**overrides):
        env=self.env();env.update(overrides)
        with self.assertRaisesRegex(RuntimeError,'^Production configuration incomplete or invalid$'):
            read_configuration('account',env)

    def test_account(self): self.assertEqual(read_configuration('account',self.env())['issuer'],'https://clerk.example.com')
    def test_business(self): self.assertTrue(read_configuration('business',self.env('business'))['secret'].startswith('sk_live_'))
    def test_disabled_gates(self):
        for key in ('VOID_PROD_ENABLED','VOID_PROD_RELEASE_APPROVED','VOID_PROD_EDGE_RATE_LIMIT_VERIFIED'):
            self.reject(**{key:'false'})
    def test_mixed_environment(self): self.reject(VOID_V2_STAGE_ENABLED='true')
    def test_wrong_host(self): self.reject(VOID_PROD_DATABASE_HOST=NONPRODUCTION_HOSTS[0])
    def test_wrong_role(self): self.reject(VOID_PROD_DATABASE_URL=self.env('business')['VOID_PROD_DATABASE_URL'])
    def test_same_origin(self): self.reject(VOID_PROD_BUSINESS_ORIGIN='https://account.example.com')
    def test_staging_origin(self): self.reject(VOID_PROD_ACCOUNT_ORIGIN='https://void-guardian-v2-stage.onrender.com')
    def test_development_issuer(self): self.reject(VOID_PROD_CLERK_ISSUER='https://example.clerk.accounts.dev',VOID_PROD_APPROVED_CLERK_ISSUER='https://example.clerk.accounts.dev')
    def test_development_secret(self): self.reject(VOID_PROD_CLERK_SECRET_KEY='sk_test_synthetic_secret')
    def test_staging_clerk_key(self): self.reject(VOID_PROD_CLERK_RSA_PEM_B64=self.old_rsa)
    def test_staging_lease_key(self): self.reject(VOID_PROD_LEASE_PUBLIC_KEY=STAGE_LEASE)
    def test_same_signing_keys(self): self.reject(VOID_PROD_RELEASE_PUBLIC_KEY=self.lease)
    def test_reused_pepper(self): self.reject(VOID_PROD_NONPROD_PEPPER_HASHES_JSON=json.dumps([hashlib.sha256(bytes.fromhex('ab'*32)).hexdigest()]))
    def test_missing_inventory(self): self.reject(VOID_PROD_NONPROD_CLERK_KEYS_JSON='[]')
    def test_no_owner(self): self.reject(VOID_PROD_OWNER_IDENTITIES_JSON='{}')

    def test_locked_configuration_validation_does_not_enable_startup(self):
        env=self.env()
        env.update(VOID_PROD_ENABLED='false',VOID_PROD_RELEASE_APPROVED='false',
                   VOID_PROD_EDGE_RATE_LIMIT_VERIFIED='false',VOID_PROD_PREFLIGHT_ENABLED='true')
        self.assertEqual(validate_configuration('account',env)['issuer'],'https://clerk.example.com')
        with self.assertRaises(RuntimeError):
            read_configuration('account',env)
        self.assertEqual(env['VOID_PROD_ENABLED'],'false')

    def test_locked_validation_rejects_missing_inventory(self):
        env=self.env()
        env.update(VOID_PROD_ENABLED='false',VOID_PROD_NONPROD_PEPPER_HASHES_JSON='[]')
        with self.assertRaises(RuntimeError):
            validate_configuration('account',env)

    def test_active_preflight_is_rejected(self):
        self.reject(VOID_PROD_PREFLIGHT_ENABLED='true')
