"""공고 목록(feed/items.json)이 앱에서 읽을 수 있는 형식인지 검사한다. 사용: python3 tools/check_feed.py"""
import json, re, sys, datetime as d
f = json.load(open('feed/items.json', encoding='utf-8')); bad = []; ids = set()
CATS = {'지원·혜택','주거','장학금','교내 공지','금융·세금','교통·문화·통신','자격증','인턴','대외활동','공모전','군인'}
def day(x): d.date.fromisoformat(x); assert len(x) == 10
if not re.fullmatch(r'\d{4}-\d\d-\d\dT\d\d:\d\d:00\+09:00', f['updated']): bad.append('updated 형식')
if not f['items']: bad.append('공고가 없음')
for i in f['items']:
    n = i.get('id', '?')
    try:
        assert re.fullmatch(r'[a-z0-9-]{3,60}', n), 'id'
        assert n not in ids, 'id 중복'; ids.add(n)
        for k in ('title', 'org', 'target', 'one', 'src'): assert isinstance(i[k], str) and i[k].strip(), k
        assert i['cat'] in CATS, 'cat'; assert i['url'].startswith('https://'), 'url'; assert i['sure'] in (1, 2, 3), 'sure'
        for k in ('start', 'end', 'posted'):
            if k in i: day(i[k])
        assert 'end' in i or i.get('when'), 'end 나 when 이 필요'
        if 'start' in i and 'end' in i: assert i['start'] <= i['end'], '시작일이 마감일보다 늦음'
        if 'time' in i: assert 'end' in i and re.fullmatch(r'([01]\d|2[0-3]):[0-5]\d', i['time']), 'time'
        for r in i['info']: assert len(r) == 2 and all(isinstance(x, str) for x in r), 'info'
        for r in i['steps']:
            assert len(r) in (1, 2) and isinstance(r[0], str), 'steps'
            if len(r) == 2: day(r[1])
        assert i['docs'] and all(isinstance(x, str) for x in i['docs']), 'docs'
    except Exception as e: bad.append(f'{n}: {e!r}')
print('\n'.join(bad) or f"정상: {len(ids)}건"); sys.exit(bool(bad))
