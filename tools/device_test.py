"""가상 휴대폰에서 앱을 실제로 눌러 보는 시험. GitHub Actions 에서만 쓴다."""
import json, re, subprocess, time, urllib.request, websocket
PK = 'kr.youthalert'; OUT = 'out/'
def sh(*a, ok=False):
    r = subprocess.run(['adb', 'shell', *a], capture_output=True, text=True)
    return r.stdout + r.stderr
def shot(n): open(OUT + n + '.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def check(name, cond, info=''):
    print(('통과 ' if cond else '실패 ') + name, info, flush=True); FAIL.extend([] if cond else [name])
FAIL = []
class Page:
    def __init__(s):
        for _ in range(40):
            pid = sh('pidof', PK).strip()
            if pid:
                subprocess.run(['adb', 'forward', 'tcp:9222', 'localabstract:webview_devtools_remote_' + pid], capture_output=True)
                try:
                    t = json.load(urllib.request.urlopen('http://127.0.0.1:9222/json', timeout=5))
                    s.ws = websocket.create_connection(t[0]['webSocketDebuggerUrl'], suppress_origin=True, timeout=20); return
                except Exception as e: err = e
            time.sleep(2)
        raise SystemExit('화면에 연결하지 못함: ' + sh('logcat', '-d', '-t', '200'))
    def __call__(s, js):
        s.ws.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': js, 'returnByValue': True}}))
        while True:
            m = json.loads(s.ws.recv())
            if m.get('id') == 1:
                if 'exceptionDetails' in m['result']: raise RuntimeError(m['result'])
                return m['result']['result'].get('value')
q = lambda uri, *a: sh('content', 'query', '--uri', uri, *a)
U = 'content://com.android.calendar/calendars'
print(sh('content', 'insert', '--uri', f"'{U}?caller_is_syncadapter=true&account_name=phone&account_type=LOCAL'", *sum([['--bind', b] for b in (
    'account_name:s:phone', 'account_type:s:LOCAL', 'name:s:mine', 'calendar_displayName:s:MyCal', 'calendar_access_level:i:700', 'ownerAccount:s:phone', 'visible:i:1', 'sync_events:i:1', 'calendar_color:i:255')], [])))
sh('settings', 'put', 'global', 'auto_time_zone', '0'); sh('cmd', 'alarm', 'set-timezone', 'Asia/Seoul')
for p in ('READ_CALENDAR', 'WRITE_CALENDAR', 'POST_NOTIFICATIONS'): print(sh('pm', 'grant', PK, 'android.permission.' + p))
sh('am', 'start', '-W', '-n', PK + '/.MainActivity')
g = Page(); time.sleep(8); shot('1_home')
check('공고 표시', (g("document.querySelectorAll('.it').length") or 0) > 0, g("document.querySelector('#note').textContent"))
check('인터넷에서 목록 받기', g('YouthApp.checked()') > 0)
ID = g("""(()=>{const F=JSON.parse(YouthApp.feed()).items,n=new Date(Date.now()+3*864e5).toISOString().slice(0,10);return F.find(i=>i.end>n&&i.time&&i.steps.length>1&&i.start<=new Date().toISOString().slice(0,10)).id})()""")
g(f"onOpen('{ID}')"); time.sleep(1); g("document.querySelector('.go').scrollIntoView()"); time.sleep(1); shot('2_detail')
g("document.querySelector('[data-go]').click()"); time.sleep(1); shot('3_pick')
g("document.querySelector('[data-cal]').click()"); time.sleep(2); shot('4_saved')
msg = g("document.querySelector('#msg').textContent"); n = int((re.search(r'일정 (\d+)개', msg) or [0, 0])[1])
check('캘린더에 저장', n > 0, msg)
E = 'content://com.android.calendar/events'
rows = lambda: [l for l in q(E, '--projection', 'title:dtstart:dtend:allDay:eventTimezone:deleted').splitlines() if 'deleted=0' in l]
print('\n'.join(rows())); check('폰 캘린더의 일정 수', len(rows()) == n, f'{len(rows())}/{n}')
rem = q('content://com.android.calendar/reminders', '--projection', 'minutes'); check('미리 알림', rem.count('minutes=') == n)
exp = g(f"""(()=>{{const i=JSON.parse(YouthApp.feed()).items.find(i=>i.id==='{ID}');return new Date(i.end+'T'+i.time+':00+09:00').getTime()}})()""")
check('마감 시각', any(f'dtend={exp},' in l for l in rows()), exp)
g("document.querySelector('[data-go]').click()"); time.sleep(2); check('다시 넣어도 중복 없음', len(rows()) == n, len(rows()))
# 새 공고와 일정 변경 알림: 본 목록에서 하나를 지우고, 넣어 둔 일정의 비교값을 바꾼 뒤 확인 작업을 돌린다
sh('input', 'keyevent', 'HOME'); time.sleep(3); sh('am', 'kill', PK); time.sleep(3); check('앱 종료됨', not sh('pidof', PK).strip())
P = f'/data/data/{PK}/shared_prefs/app.xml'; x = sh('run-as', PK, 'cat', P)
x2 = x.replace('<string>asvf</string>', '').replace('&quot;sig&quot;:&quot;', '&quot;sig&quot;:&quot;old')
check('시험용 상태 준비', x2 != x and x2.count('old') >= 1)
subprocess.run(['adb', 'shell', f"run-as {PK} sh -c 'cat > {P}'"], input=x2, text=True)
print(sh('cmd', 'jobscheduler', 'run', '-f', PK, '1')); time.sleep(12)
N = sh('dumpsys', 'notification', '--noredact'); sh('cmd', 'statusbar', 'expand-notifications'); time.sleep(2); shot('5_notice')
check('새 공고 알림', '새 공고:' in N); check('일정 변경 알림', '일정이 바뀌었어요' in N)
sh('cmd', 'statusbar', 'collapse'); sh('am', 'start', '-W', '-n', PK + '/.MainActivity', '--es', 'open', ID)
g = Page(); time.sleep(5); shot('6_changed'); check('변경 전 묻기', g("!!document.querySelector('.chg')")); check('묻기 전에는 그대로', len(rows()) == n)
g("document.querySelector('[data-chg=\"1\"]').click()"); time.sleep(2); check('승인하면 바꾸기', len(rows()) == n and not g("!!document.querySelector('.chg')"), len(rows()))
g("document.querySelector('[data-del]').click()"); time.sleep(2); check('캘린더에서 빼기', len(rows()) == 0, len(rows()))
crash = sh('logcat', '-d', '-b', 'crash'); check('비정상 종료 없음', PK not in crash, crash[-1500:])
print('실패 항목:', FAIL or '없음'); raise SystemExit(bool(FAIL))
