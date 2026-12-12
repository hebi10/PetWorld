import base64
import copy
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).with_name('prepare_android_config.py').resolve()
PROD = 'petworld-prod-3b5c5'
PACKAGE = 'com.haebi.petworld'
ENV = 'PETWORLD_PROD_GOOGLE_SERVICES_JSON_BASE64'


def export():
    return {
        'project_info': {'project_id': PROD, 'project_number': '4567890',
                         'storage_bucket': PROD + '.firebasestorage.app'},
        'client': [{
            'client_info': {'mobilesdk_app_id': '1:4567890:android:1234567890abcdef',
                            'android_client_info': {'package_name': PACKAGE}},
            'oauth_client': [
                {'client_type': 3, 'client_id': '4567890-example.apps.googleusercontent.com'},
                {'client_type': 1, 'client_id': '4567890-android.apps.googleusercontent.com',
                 'android_info': {'package_name': PACKAGE, 'certificate_hash': 'a' * 40}}],
            'api_key': [{'current_key': 'example-value-not-for-logs'}],
        }],
        'configuration_version': '1',
    }


class AndroidConfigTest(unittest.TestCase):
    def run_case(self, config=None, variant='release', real=True, previous=None, signer='a' * 40):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'app/src' / variant / 'google-services.json'
            if previous:
                path.parent.mkdir(parents=True)
                path.write_text(previous)
            env = {k: v for k, v in os.environ.items() if 'GOOGLE_SERVICES' not in k and k != 'GITHUB_OUTPUT'}
            env.pop('PETWORLD_PLAY_APP_SIGNING_SHA1', None)
            if signer is not None:
                env['PETWORLD_PLAY_APP_SIGNING_SHA1'] = signer
            if config is not None:
                env[ENV] = base64.b64encode(json.dumps(config).encode()).decode()
            cmd = [sys.executable, str(SCRIPT), variant]
            if real:
                cmd.append('--use-console-export')
            result = subprocess.run(cmd, cwd=tmp, capture_output=True, text=True, env=env)
            self.assertNotIn('example-value-not-for-logs', result.stdout + result.stderr)
            self.assertNotIn('Traceback', result.stderr)
            if result.returncode:
                self.assertEqual(previous, path.read_text() if path.exists() else None)
                return None
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            return json.loads(path.read_text())

    def test_minimal_production_export(self):
        data = export()
        data['client'][0]['services'] = {'unrelated': True}
        actual = self.run_case(data)
        self.assertIsNotNone(actual)
        self.assertEqual(PROD, actual['project_info']['project_id'])
        self.assertNotIn('services', actual['client'][0])
        self.assertEqual([3], [o['client_type'] for o in actual['client'][0]['oauth_client']])

    def test_production_requires_expected_play_app_signer(self):
        for invalid in [None, '', 'a' * 39, 'b' * 40, 'aa::' * 20, 'a' * 64]:
            with self.subTest(signer=invalid):
                self.assertIsNone(self.run_case(export(), signer=invalid))
        self.assertIsNotNone(self.run_case(export(), signer=':'.join(['AA'] * 20)))

    def test_other_registered_signers_do_not_override_play_signer(self):
        c = export()
        android = copy.deepcopy(c['client'][0]['oauth_client'][1])
        android['android_info']['certificate_hash'] = 'b' * 40
        c['client'][0]['oauth_client'].insert(0, android)
        self.assertIsNotNone(self.run_case(c))
        self.assertIsNone(self.run_case(c, signer='c' * 40))

    def test_requested_live_export_never_falls_back_to_fixtures(self):
        self.assertIsNone(self.run_case())
        self.assertIsNone(self.run_case(export(), 'firebaseDev'))
        self.assertIsNone(self.run_case([], 'release'))

    def test_existing_config_is_preserved(self):
        self.assertIsNone(self.run_case(export(), previous='untouched'))
        self.assertIsNone(self.run_case(real=False, previous='untouched'))

    def test_live_project_bucket_package_key_and_clients_are_bound(self):
        for field in ['project_id', 'project_number', 'storage_bucket']:
            c = export()
            c['project_info'][field] = 'petworld-dev'
            self.assertIsNone(self.run_case(c))
        for bad in ['package', 'app_id', 'web', 'android', 'wrong_android', 'bad_sha', 'key', 'duplicate', 'multiple_web']:
            with self.subTest(bad=bad):
                c = export()
                client = c['client'][0]
                if bad == 'package':
                    client['client_info']['android_client_info']['package_name'] += '.dev'
                if bad == 'app_id':
                    client['client_info']['mobilesdk_app_id'] = '1:9876:android:12345678'
                if bad == 'web':
                    client['oauth_client'].pop(0)
                if bad == 'android':
                    client['oauth_client'].pop()
                if bad == 'wrong_android':
                    client['oauth_client'][1]['android_info']['package_name'] += '.dev'
                if bad == 'bad_sha':
                    client['oauth_client'][1]['android_info']['certificate_hash'] = 'absent'
                if bad == 'key':
                    client['api_key'] = []
                if bad == 'duplicate':
                    c['client'].append(copy.deepcopy(client))
                if bad == 'multiple_web':
                    client['oauth_client'].append(copy.deepcopy(client['oauth_client'][0]))
                self.assertIsNone(self.run_case(c))

    def test_synthetic_release_is_isolated_from_development_and_console_exports(self):
        prod = self.run_case(export(), real=False)
        dev = self.run_case(export(), 'firebaseDev', real=False)
        self.assertEqual('fake-ci-key', prod['client'][0]['api_key'][0]['current_key'])
        self.assertEqual(PROD + '.firebasestorage.app', prod['project_info']['storage_bucket'])
        self.assertEqual(3, prod['client'][0]['oauth_client'][0]['client_type'])
        self.assertNotIn('oauth_client', dev['client'][0])
        self.assertEqual('petworld-dev', dev['project_info']['project_id'])


if __name__ == '__main__':
    unittest.main()
