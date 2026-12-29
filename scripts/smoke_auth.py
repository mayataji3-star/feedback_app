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
request('/api/reports/weekly', expected=401)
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
weekly = request('/api/reports/weekly')
assert weekly['totalComments'] == 1
assert weekly['timeZone'] == 'Asia/Amman'
assert sum(row['count'] for row in weekly['categories']) == 1
assert sum(row['count'] for row in weekly['sources']) == 1
invite_email = f'invited-{uuid.uuid4().hex}@example.com'
invitation = request('/api/invitations', 'POST', {'email': invite_email}, csrf, expected=201)
assert invitation['invitePath'].startswith('/signup#invite=')
invite_token = invitation['invitePath'].split('#invite=', 1)[1]
old_cookie = '; '.join(f'{cookie.name}={cookie.value}' for cookie in cookies)
request('/api/auth/logout', 'POST', {}, csrf, expected=204)
request('/api/auth/me', expected=401)
request('/api/auth/me', expected=401, cookie=old_cookie)
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
preview = request('/api/auth/invitation', 'POST', {'token': invite_token}, csrf)
assert preview['email'] == invite_email
member = request('/api/auth/signup', 'POST', {'email': invite_email, 'password': password, 'invitationToken': invite_token}, csrf, expected=201)
request('/api/auth/login', 'POST', {'email': invite_email, 'password': password}, csrf, form=True)
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
assert request('/api/membership')['role'] == 'MEMBER'
assert any(row['id'] == saved['id'] for row in request('/api/feedback')['entries'])
request('/api/invitations', 'POST', {'email': 'blocked@example.com'}, csrf, expected=403)
request('/api/auth/signup', 'POST', {'email': invite_email, 'password': password, 'invitationToken': invite_token}, csrf, expected=400)
assert len(request('/api/team')['members']) == 2
assert request('/api/reports/weekly')['totalComments'] == 1
request(f"/api/feedback/{saved['id']}/category", 'PATCH', {'category': 'SERVICE'}, csrf)
request(f"/api/team/{account['id']}", 'DELETE', csrf=csrf, expected=403)
member_cookies, member_client = cookies, client
member_cookie = '; '.join(f'{cookie.name}={cookie.value}' for cookie in cookies)
# A separate browser session keeps the member logged in while the owner removes them.
cookies = http.cookiejar.CookieJar()
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cookies))
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
request('/api/auth/login', 'POST', {'email': email, 'password': password}, csrf, form=True)
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
request(f"/api/team/{account['id']}", 'DELETE', csrf=csrf, expected=409)
request(f"/api/team/{member['id']}", 'DELETE', csrf=csrf, expected=204)
assert len(request('/api/team')['members']) == 1
request('/api/feedback', cookie=member_cookie, expected=403)
request('/api/reports/weekly', cookie=member_cookie, expected=403)
reinvite = request('/api/invitations', 'POST', {'email': invite_email.upper()}, csrf, expected=201)
rejoin_token = reinvite['invitePath'].split('#invite=', 1)[1]
request('/api/invitations', 'POST', {'email': email}, csrf, expected=409)
request('/api/auth/logout', 'POST', {}, csrf, expected=204)
cookies, client = member_cookies, member_client
request('/api/auth/csrf', expected=204)
csrf = {'headerName': 'X-XSRF-TOKEN', 'token': next(cookie.value for cookie in cookies if cookie.name == 'XSRF-TOKEN')}
request('/api/feedback', expected=403)
assert request('/api/auth/invitation', 'POST', {'token': rejoin_token}, csrf)['existingAccount'] is True
request('/api/invitations/accept', 'POST', {'token': rejoin_token}, csrf, expected=204)
assert request('/api/auth/me')['id'] == member['id']
assert request('/api/membership')['role'] == 'MEMBER'
assert len(request('/api/team')['members']) == 2
request('/api/invitations/accept', 'POST', {'token': rejoin_token}, csrf, expected=400)
request('/api/auth/logout', 'POST', {}, csrf, expected=204)
print('PASS: sessions, feedback, invitations, member permissions, categories, team list, owner protection weekly database counts and removal/rejoin with the same account and live session.')
