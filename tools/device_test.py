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
mins = lambda: sorted(int(x) for x in re.findall(r'minutes=(-?\d+)', q('content://com.android.calendar/reminders', '--projection', 'minutes')))
day = sum('allDay=1' in r for r in rows()); check('기본 알림: 당일, 전날, 3시간 전', mins().count(-540) == day and mins().count(900) == day and mins().count(120) == n - day and len(mins()) == day * 2 + (n - day) * 3, mins())
g("(()=>{const x=document.querySelector('[data-w=prev]');x.click()})()"); time.sleep(2)
check('전날 끄면 넣은 일정에도 적용', len(mins()) == day + (n - day) * 2 and 900 not in mins(), str(mins()) + (g("document.querySelector('#almsg').textContent") or ''))
g("document.querySelector('[data-al]').click()"); time.sleep(1); shot('8_alarm'); g(f"onOpen('{ID}')"); time.sleep(1)
g("(()=>{const x=document.querySelector('[data-w=prev]');x.click()})()"); time.sleep(2); check('다시 켜기', len(mins()) == day * 2 + (n - day) * 3)
# 하루 종일 일정의 당일 오전 9시 알림이 실제로 그 시각에 잡히는지 캘린더 저장소의 알림 예약표로 본다
import datetime as dt
KST = dt.timezone(dt.timedelta(hours=9)); now = dt.datetime.now(KST); D9 = (now if now.hour < 9 else now + dt.timedelta(days=1)).replace(hour=9, minute=0, second=0, microsecond=0)
g("YouthApp.put('1',JSON.stringify({id:'zz',title:'당일',note:'',events:[{k:'t',d:'" + D9.strftime('%Y-%m-%d') + "',t:''}]}),'z')"); time.sleep(20)
al = q('content://com.android.calendar/calendar_alerts', '--projection', 'alarmTime:minutes'); check('당일 오전 9시에 울리도록 예약', f'alarmTime={int(D9.timestamp()*1000)}' in al, al)
g("YouthApp.remove('zz')"); time.sleep(2)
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
# 화면 자동 반영: 새 화면을 넣어 두면 바뀌고, 담은 내용은 남고, 고장 난 화면이면 되돌아간다
def restart(): sh('input', 'keyevent', 'HOME'); time.sleep(2); sh('am', 'force-stop', PK); time.sleep(2); sh('am', 'start', '-W', '-n', PK + '/.MainActivity')
def put_ui(n, html, apk): subprocess.run(['adb', 'shell', f"run-as {PK} sh -c 'cat > /data/data/{PK}/files/ui.json'"], input=json.dumps({'ui': n, 'api': 2, 'apk': apk, 'html': html}), text=True)
H = open('app/src/main/assets/index.html', encoding='utf-8').read()
g(f"onOpen('{ID}')"); time.sleep(1); g("document.querySelector('[data-k=\"0\"]').click()"); time.sleep(1)
before = g("localStorage.getItem('youth1')"); check('체크 저장', '"done":{"' in before)
put_ui(900001, H.replace('<h1>청년 기회 알리미</h1>', '<h1>새 화면 시험</h1>'), 900001); restart(); g = Page(); time.sleep(15); shot('7_newui')
check('새 화면 적용', g("document.querySelector('h1').textContent") == '새 화면 시험', g('YouthApp.info()'))
check('새 화면에서도 내용 유지', json.loads(g("localStorage.getItem('youth1')"))['done'] == json.loads(before)['done'])
check('공고도 표시', g("document.querySelectorAll('.it').length") > 0)
check('새 버전 안내', '새 버전' in (g("document.querySelector('#alert').textContent") or ''))
check('새 버전 알림', '앱 새 버전이 나왔어요' in sh('dumpsys', 'notification', '--noredact'))
put_ui(900002, '<html><body>broken<script>throw 1</script></body></html>', 0); restart(); time.sleep(16); g = Page(); time.sleep(2)
check('고장 난 화면이면 되돌리기', g("document.querySelector('h1')?.textContent") == '청년 기회 알리미' and g("document.querySelectorAll('.it').length") > 0, g('YouthApp.info()'))
put_ui(900003, H.replace('content="2"', 'content="9"'), 0); subprocess.run(['adb', 'shell', f"run-as {PK} sed -i 's/\"api\": 2/\"api\": 9/' files/ui.json"]); restart(); g = Page(); time.sleep(4)
check('이 앱이 못 쓰는 화면은 건너뛰기', json.loads(g('YouthApp.info()'))['ui'] == 0, g('YouthApp.info()'))
crash = sh('logcat', '-d', '-b', 'crash'); check('비정상 종료 없음', PK not in crash, crash[-1500:])
print('실패 항목:', FAIL or '없음'); raise SystemExit(bool(FAIL))
