"""Bundle GitHub PR contributors before building the APK."""

import json
import os
from pathlib import Path
import re
import urllib.request


ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'app/src/main/assets/contributors'
REPOSITORY = 'Luckyumimi/Color-lyric'
PER_PAGE = 100
MAX_PAGES = 10
MAX_AVATAR_BYTES = 256 * 1024
LOGIN = re.compile(r'[A-Za-z0-9][A-Za-z0-9-]{0,38}')


def merged_authors():
    headers = {'Accept': 'application/vnd.github+json', 'User-Agent': 'Color-lyric-build'}
    if token := os.environ.get('GH_TOKEN'):
        headers['Authorization'] = f'Bearer {token}'
    authors = {}
    for page in range(1, MAX_PAGES + 1):
        url = (f'https://api.github.com/repos/{REPOSITORY}/pulls'
               f'?state=closed&base=main&per_page={PER_PAGE}&page={page}')
        request = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(request, timeout=8) as response:
            pulls = json.load(response)
            has_more = 'rel="next"' in response.headers.get('Link', '')
        if not isinstance(pulls, list):
            raise ValueError('Unexpected GitHub pull request response')
        for pull in pulls:
            user = pull.get('user') or {}
            login = user.get('login', '')
            if pull.get('merged_at') and user.get('type') == 'User' and LOGIN.fullmatch(login):
                authors[login.lower()] = (login, user['id'])
        if not has_more:
            return authors
    raise ValueError('GitHub pull request pagination limit reached')


def bundle_avatar(path, user_id):
    # GitHub account ID keeps avatar downloads on the expected host.
    url = f'https://avatars.githubusercontent.com/u/{int(user_id)}?s=96&v=4'
    with urllib.request.urlopen(url, timeout=4) as response:
        if response.headers.get_content_type() not in {'image/png', 'image/jpeg', 'image/webp'}:
            return
        image = response.read(MAX_AVATAR_BYTES + 1)
    if 0 < len(image) <= MAX_AVATAR_BYTES:
        path.write_bytes(image)


def main():
    fallback = json.loads((ASSETS / 'roster.json').read_text(encoding='utf-8'))
    roster = {login.lower(): login for login in fallback}
    known_avatars = ROOT / 'app/src/main/res/drawable-nodpi'
    output = ASSETS / 'generated'
    output.mkdir(exist_ok=True)
    try:
        authors = merged_authors()
    except (OSError, ValueError, KeyError, TypeError) as error:
        print(f'无法更新贡献者名单，使用内置名单（{type(error).__name__}）。')
        authors = {}
    for key, (login, user_id) in sorted(authors.items()):
        roster.setdefault(key, login)
        if any(known_avatars.glob(f'about_{key}.*')):
            continue
        try:
            bundle_avatar(output / f'{key}.img', user_id)
        except (OSError, ValueError, TypeError):
            print(f'头像下载失败，使用默认头像：{login}')
    (output / 'roster.json').write_text(
        json.dumps(list(roster.values()), indent=2) + '\n', encoding='utf-8',
    )
    print(f'已准备 {len(roster)} 位贡献者。')


if __name__ == '__main__':
    main()
