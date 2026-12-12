"""Write only the selected Android client, never a service account or an unrelated app."""
import argparse
import base64
import binascii
import json
import os
from pathlib import Path
import re


def console_client(encoded, project, package, production):
    raw = json.loads(base64.b64decode(encoded, validate=True))
    info = raw['project_info']
    number = info['project_number']
    bucket = project + '.firebasestorage.app'
    if (info['project_id'] != project or not re.fullmatch(r'[1-9][0-9]+', number) or
            info.get('storage_bucket') != bucket):
        raise ValueError()
    client, = [c for c in raw['client']
               if c['client_info']['android_client_info']['package_name'] == package]
    app_id = client['client_info']['mobilesdk_app_id']
    if not re.fullmatch(r'1:' + number + r':android:[0-9a-f]+', app_id):
        raise ValueError()
    web, = [c['client_id'] for c in client['oauth_client'] if c['client_type'] == 3]
    key, = [k['current_key'] for k in client['api_key'] if k.get('current_key')]
    if (not re.fullmatch(number + r'-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com', web)
            or not isinstance(key, str) or not key.strip() or key == 'fake-ci-key'):
        raise ValueError()
    if production:
        expected = os.environ['PETWORLD_PLAY_APP_SIGNING_SHA1']
        if not re.fullmatch(r'(?:[0-9a-fA-F]{40}|(?:[0-9a-fA-F]{2}:){19}[0-9a-fA-F]{2})', expected):
            raise ValueError()
        expected = expected.replace(':', '').lower()
    if production and not any(
        c['client_type'] == 1 and c.get('android_info', {}).get('package_name') == package
        and c['android_info'].get('certificate_hash', '').lower() == expected
        and re.fullmatch(number + r'-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com', c.get('client_id', ''))
        for c in client['oauth_client']
    ):
        raise ValueError()
    return {
        'project_info': {'project_number': number, 'project_id': project, 'storage_bucket': bucket},
        'client': [{
            'client_info': {'mobilesdk_app_id': app_id, 'android_client_info': {'package_name': package}},
            'api_key': [{'current_key': key}],
            'oauth_client': [{'client_type': 3, 'client_id': web}],
        }],
        'configuration_version': '1',
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('variant', choices=('firebaseDev', 'release'))
    parser.add_argument('--use-console-export', action='store_true')
    args = parser.parse_args()
    development = args.variant == 'firebaseDev'
    project = 'petworld-dev' if development else 'petworld-prod-3b5c5'
    package = 'com.haebi.petworld.dev' if development else 'com.haebi.petworld'
    if args.use_console_export:
        name = 'PETWORLD_' + ('DEV' if development else 'PROD') + '_GOOGLE_SERVICES_JSON_BASE64'
        try:
            config = console_client(os.environ[name], project, package, not development)
        except (binascii.Error, ValueError, KeyError, TypeError, AttributeError):
            raise SystemExit(f'Missing or invalid {args.variant} Android client, bucket, OAuth or signing configuration') from None
        source = 'console-export'
    else:
        config = {
            'project_info': {'project_number': '1234567890', 'project_id': project},
            'client': [{
                'client_info': {'mobilesdk_app_id': '1:1234567890:android:0000000000000000',
                                'android_client_info': {'package_name': package}},
                'api_key': [{'current_key': 'fake-ci-key'}],
            }],
            'configuration_version': '1',
        }
        if not development:
            config['project_info']['storage_bucket'] = project + '.firebasestorage.app'
            config['client'][0]['oauth_client'] = [{'client_type': 3, 'client_id': 'release-ci.invalid'}]
        source = 'fixture'

    path = Path('app/src') / args.variant / 'google-services.json'
    path.parent.mkdir(parents=True, exist_ok=True)
    try:
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    except FileExistsError:
        raise SystemExit('Firebase configuration already exists. Refusing to overwrite it.') from None
    with os.fdopen(fd, 'w', encoding='utf-8') as stream:
        json.dump(config, stream)
    if output := os.environ.get('GITHUB_OUTPUT'):
        with open(output, 'a', encoding='utf-8') as stream:
            stream.write(f'source={source}\n')
    print(f'Prepared {args.variant} configuration from {source}')


if __name__ == '__main__':
    main()
