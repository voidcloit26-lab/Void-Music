import unittest
from guardian.production_target import connection_options, DATABASE, ROLES


class ProductionTargetTests(unittest.TestCase):
    host = 'ep-prod.example.neon.tech'
    stage = 'ep-stage.example.neon.tech'

    def url(self, service='account'):
        return f'postgresql://{ROLES[service]}:fake%40secret@{self.host}/{DATABASE}?sslmode=verify-full&channel_binding=require'

    def check(self, url=None, **overrides):
        options = dict(service='account', approved_host=self.host, staging_hosts=[self.stage])
        options.update(overrides)
        return connection_options(self.url() if url is None else url, **options)

    def test_account(self):
        self.assertEqual(self.check()['password'], 'fake@secret')

    def test_business(self):
        self.assertEqual(self.check(self.url('business'), service='business')['user'], ROLES['business'])

    def test_wrong_role(self):
        with self.assertRaises(ValueError): self.check(self.url('business'))

    def test_wrong_database(self):
        with self.assertRaises(ValueError): self.check(self.url().replace(DATABASE, 'void_guardian_v2_stage'))

    def test_wrong_host(self):
        with self.assertRaises(ValueError): self.check(self.url().replace(self.host, self.stage))

    def test_pooler_alias(self):
        with self.assertRaises(ValueError): self.check(staging_hosts=['ep-prod-pooler.example.neon.tech'])

    def test_missing_stage_inventory(self):
        with self.assertRaises(ValueError): self.check(staging_hosts=[])

    def test_tls(self):
        for mode in ('disable', 'require', 'verify-ca'):
            with self.subTest(mode=mode), self.assertRaises(ValueError): self.check(self.url().replace('verify-full', mode))

    def test_channel_binding(self):
        for suffix in ('', '&channel_binding=disable', '&channel_binding=require&hostaddr=127.0.0.1'):
            with self.subTest(suffix=suffix), self.assertRaises(ValueError): self.check(self.url().split('&')[0]+suffix)

    def test_duplicate_options(self):
        with self.assertRaises(ValueError): self.check(self.url().replace('channel_binding=require', 'sslmode=verify-full'))

    def test_secret_redaction(self):
        with self.assertRaises(ValueError) as err: self.check(self.url()+'#secret')
        self.assertNotIn('secret', str(err.exception))

    def test_controls(self):
        for url in (self.url().replace('fake', '%00'), self.url()+'\n', self.url().replace('@', '\t@')):
            with self.subTest(url=url), self.assertRaises(ValueError): self.check(url)

    def test_invalid_approved_endpoint(self):
        with self.assertRaises(ValueError): self.check(approved_host='evil.neon.tech.example.org')

    def test_port(self):
        with self.assertRaises(ValueError): self.check(self.url().replace(self.host, self.host+':5433'))
