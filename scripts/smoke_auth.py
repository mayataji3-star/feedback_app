#!/usr/bin/env python3
"""Check session authentication and feedback through the app's public address."""
import argparse
import http.cookiejar
import json
import secrets
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

parser = argparse.ArgumentParser()
parser.add_argument('--base-url', default='http://localhost:4200')
args = parser.parse_args()
base = args.base_url.rstrip('/')
cookies = http.cookiejar.CookieJar()
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cookies))

def request(path, method='GET', body=None, csrf=None, form=False, expected=200, cookie=None):
    headers = {}
    if csrf:
        headers[csrf['headerName']] = csrf['token']
    if body is not None:
        headers['Content-Type'] = 'application/x-www-form-urlencoded' if form else 'application/json'
        body = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
    if cookie:
        headers['Cookie'] = cookie
    req = urllib.request.Request(base + path, data=body, headers=headers, method=method)
    try:
        response = client.open(req, timeout=10)
    except urllib.error.HTTPError as error:
        response = error
    data = response.read()
    if response.code != expected:
        raise AssertionError(f'{method} {path}: expected {expected}, received {response.code}')
    return json.loads(data) if data else None

for attempt in range(90):
    try:
        if request('/api/health')['status'] == 'UP':
            break
    except (OSError, AssertionError, ValueError):
        pass
    time.sleep(2)
else:
    raise SystemExit('Application did not become healthy.')

request('/api/auth/me', expected=401)
email = f'smoke-{uuid.uuid4().hex}@example.com'
password = secrets.token_urlsafe(20)
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
account = request('/api/auth/signup', 'POST', {'email': email, 'password': password, 'cafeName': 'Smoke Test Cafe'}, csrf, expected=201)
request('/api/auth/login', 'POST', {'email': email.upper(), 'password': password}, csrf, form=True)
assert request('/api/auth/me')['id'] == account['id']
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
saved = request('/api/feedback', 'POST', {'comment': 'Authenticated CI smoke test', 'source': 'OTHER', 'requestId': str(uuid.uuid4())}, csrf, expected=201)
assert saved['authorEmail'] == account['email']
assert any(row['id'] == saved['id'] and row['authorEmail'] == account['email'] for row in request('/api/feedback')['entries'])
old_cookie = '; '.join(f'{cookie.name}={cookie.value}' for cookie in cookies)
request('/api/auth/logout', 'POST', {}, csrf, expected=204)
request('/api/auth/me', expected=401)
request('/api/auth/me', expected=401, cookie=old_cookie)
print('PASS: signup, session login, current user, feedback save/read, logout and invalidated-cookie rejection.')
