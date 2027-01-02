"""Clicks through the whole app in a browser, against the running container.

    python docker/all-in-one/e2e.py            the full journey, from an empty database
    python docker/all-in-one/e2e.py --after-restart   checks that the data survived
"""
import json
import os
import re
import sys
import time
import urllib.request

from playwright.sync_api import expect, sync_playwright

U = 'http://localhost:8080'
MAIL = 'http://localhost:8025/api/v1'
S = os.environ.get('SHOTS', '/tmp/shots') + '/'
os.makedirs(S, exist_ok=True)
expect.set_options(timeout=10_000)
errors = []


def mail(kind, email):
    """The newest PIN or code sent to someone, read from the mail catcher."""
    word = {'PIN': 'PIN', 'code': 'code'}[kind]
    for _ in range(40):
        inbox = json.load(urllib.request.urlopen(f'{MAIL}/messages'))['messages']
        for m in inbox:  # Newest first
            if email not in [t['Address'] for t in m['To']]:
                continue
            text = json.load(urllib.request.urlopen(f"{MAIL}/message/{m['ID']}"))['Text']
            found = re.search(rf'{word}[^0-9]*?(\d{{6}})', text, re.S)
            if found:
                return found[1]
        time.sleep(.25)
    raise AssertionError(f'no {kind} mailed to {email}')


def after_restart(page):
    g = page()
    g.goto(U + '/login')
    g.get_by_label('Email').fill('asha@example.com')
    g.get_by_label('Password', exact=True).fill('Banyan-tree-8')
    g.get_by_role('button', name='Sign in').click()
    expect(g.locator('button[data-person]').filter(has_text='Kamala')).to_be_visible()
    g.get_by_role('link', name='Events').click()
    expect(g.get_by_role('heading', name='Wedding')).to_be_visible()
    g.screenshot(path=S + 'after_restart.png')


def journey(page):
    g=page(); g.goto(U); g.wait_for_timeout(1200); g.screenshot(path=S+'home.png',full_page=True)
    g.get_by_role('button',name=re.compile('^Leela')).click(); g.wait_for_timeout(700)
    expect(g.get_by_text('Leela is Nikhil’s mother.')).to_be_visible()
    g.goto(U+'/demo'); g.wait_for_timeout(1200); g.screenshot(path=S+'demo.png')
    g.get_by_role('button',name='Show all 21').click(); g.wait_for_timeout(900); g.get_by_role('button',name='Close details').click(); g.wait_for_timeout(600)
    g.get_by_role('button',name='Fit everyone shown').click(); g.wait_for_timeout(700); g.screenshot(path=S+'demo_all.png')
    g.get_by_role('button',name='3D').click(); g.wait_for_timeout(6000); g.screenshot(path=S+'demo_3d.png'); g.get_by_role('combobox').fill('leela'); g.keyboard.press('Enter'); g.wait_for_timeout(3000); g.screenshot(path=S+'demo_3d2.png')
    print('public ok')
    # register
    g.goto(U+'/register'); g.get_by_label('Family name').fill('Sharma family'); g.get_by_label('Your email').fill('asha@example.com')
    g.get_by_label('Password',exact=True).fill('Banyan-tree-7'); g.screenshot(path=S+'register.png'); g.get_by_role('button',name='Create family tree').click()
    g.get_by_role('button',name='Add yourself').click()
    d=g.get_by_role('dialog'); d.get_by_label('First name').fill('Asha'); d.get_by_label('Last name').fill('Sharma'); d.get_by_label('Gender').select_option('FEMALE'); d.get_by_label('Date of birth').fill('1985-04-12')
    g.screenshot(path=S+'add_self.png'); d.get_by_role('button',name='Add person').click(); expect(d).to_be_hidden(); expect(g.get_by_text('This is you')).to_be_visible()
    def add(kind,first,gender,born=None,last=None,before=None):
        g.get_by_role('button',name='Add '+kind,exact=True).click(); d=g.get_by_role('dialog')
        if last: d.get_by_label('Last name').fill(last)
        d.get_by_label('First name').fill(first); d.get_by_label('Gender').select_option(gender)
        if born: d.get_by_label('Date of birth').fill(born)
        if before: before(d)
        d.get_by_role('button',name='Add '+kind).click(); expect(d).to_be_hidden(); expect(g.get_by_text(first+' added')).to_be_visible()
    expect(g.get_by_role('button',name='Add sibling')).to_be_disabled()
    add('parent','Kamala','FEMALE','1955-01-01'); add('parent','Mohan','MALE','1950-06-06'); add('sibling','Arun','MALE','1988-02-02')
    add('spouse','Ravi','MALE','1983-03-03','Verma'); add('child','Meera','FEMALE','2012-08-08')
    # third parent rejected, shown in dialog
    g.get_by_role('button',name='Add parent',exact=True).click(); d=g.get_by_role('dialog'); d.get_by_label('First name').fill('Extra'); d.get_by_role('button',name='Add parent').click()
    expect(d.get_by_role('alert')).to_contain_text('two biological parents'); d.get_by_role('button',name='Cancel').click()
    g.wait_for_timeout(600); g.screenshot(path=S+'tree.png')
    # select mother, kinship
    g.get_by_role('button',name=re.compile('^Kamala Sharma')).first.click(); expect(g.get_by_text('Your mother')).to_be_visible()
    # edit with place
    g.get_by_role('button',name='Edit details').click(); d=g.get_by_role('dialog'); d.get_by_label('country').select_option(label='India'); d.get_by_role('button',name='Add a state').click(); d.get_by_placeholder('Name of the state').fill('Maharashtra'); d.get_by_role('button',name='Add',exact=True).click(); expect(d.get_by_label('state',exact=True)).to_have_value(re.compile('.+'))
    d.get_by_role('button',name='Add a district').click(); d.get_by_placeholder('Name of the district').fill('Satara'); d.get_by_role('button',name='Add',exact=True).click(); expect(d.get_by_label('district',exact=True)).to_have_value(re.compile('.+'))
    d.get_by_label('Their story').fill('Grew mangoes.'); g.screenshot(path=S+'edit.png'); d.get_by_role('button',name='Save changes').click(); expect(d).to_be_hidden(); expect(g.get_by_text('Satara, Maharashtra, India')).to_be_visible()
    # link Kamala and Mohan as couple via existing
    g.get_by_role('button',name='Add spouse').click(); d=g.get_by_role('dialog'); d.get_by_role('button',name='Already in the tree').click(); d.get_by_role('combobox',name='Find a person').fill('moh'); g.keyboard.press('Enter'); d.get_by_role('button',name='Link spouse').click(); expect(d).to_be_hidden()
    g.get_by_role('button',name='Edit marriage to Mohan').click(); d=g.get_by_role('dialog'); d.get_by_label('Status').select_option('WIDOWED'); d.get_by_role('button',name='Save changes').click(); expect(d).to_be_hidden(); expect(g.get_by_text(re.compile('b. 1950, Widowed'))).to_be_visible()
    # people page + events
    g.get_by_role('link',name='People').click(); expect(g.get_by_text('6 people')).to_be_visible(); expect(g.get_by_text('Your husband')).to_be_visible(); g.screenshot(path=S+'people.png')
    g.get_by_role('link',name='Events').click(); g.get_by_role('button',name='Add event').click(); d=g.get_by_role('dialog'); d.get_by_label('What happened?').fill('Wedding'); d.get_by_label('Date').fill('2010-12-12')
    for n in ('asha','ravi'): d.get_by_role('combobox',name='Add a person').fill(n); g.keyboard.press('Enter')
    d.get_by_role('button',name='Add event').click(); expect(d).to_be_hidden(); expect(g.get_by_role('heading',name='2010')).to_be_visible(); g.screenshot(path=S+'events.png')
    # invite
    g.get_by_role('link',name='Family',exact=True).click(); g.get_by_role('button',name='Invite someone').click(); d=g.get_by_role('dialog'); d.get_by_label('Name').fill('Ravi'); d.get_by_label('Email').fill('ravi@example.com'); d.get_by_role('button',name='Send invitation').click(); expect(d).to_be_hidden()
    g.get_by_label('New family line').fill('Sharma line'); g.get_by_role('button',name='Add',exact=True).click(); expect(g.get_by_text('0 people')).to_be_visible(); g.wait_for_timeout(300); g.screenshot(path=S+'family.png',full_page=True)
    # the tall main scrolls inside
    m=page(390,844,has_touch=True,is_mobile=True); m.goto(U+'/activate'); m.get_by_label('Email').fill('ravi@example.com'); m.get_by_label('6-digit PIN').fill(mail('PIN','ravi@example.com')); m.get_by_role('button',name='Continue').click()
    m.get_by_label('6-digit code').fill(mail('code','ravi@example.com')); m.get_by_role('button',name='Confirm code').click(); m.get_by_label('Password',exact=True).fill('Peepal-leaf-9'); m.get_by_role('button',name='Finish and sign in').click()
    expect(m.get_by_role('link',name='Tree',exact=True)).to_be_visible(); m.wait_for_timeout(900); m.screenshot(path=S+'m_tree.png'); expect(m.get_by_role('link',name='Family',exact=True)).to_have_count(0)
    m.get_by_role('button',name=re.compile('^Meera')).first.click(); m.wait_for_timeout(700); m.screenshot(path=S+'m_person.png'); expect(m.get_by_role('button',name='Delete',exact=True)).to_have_count(0)
    m.goto(U); m.wait_for_timeout(900); m.screenshot(path=S+'m_home.png')
    print('mobile hscroll',m.evaluate('document.documentElement.scrollWidth-innerWidth'))
    # delete as admin; keyboard nav; dark; password; sign out/in
    g.get_by_role('link',name='Tree',exact=True).click(); g.wait_for_timeout(600); node=g.locator('button[data-person]').filter(has_text='Arun'); node.click(); g.get_by_role('button',name='Delete',exact=True).click(); g.get_by_role('dialog').get_by_role('button',name='Delete person').click(); expect(node).to_have_count(0)
    me=g.locator('button[data-person]').filter(has_text='b. 1985'); me.focus(); g.keyboard.press('ArrowUp'); print('arrow up ->',g.evaluate('document.activeElement.getAttribute("aria-label")')); g.keyboard.press('Enter'); g.wait_for_timeout(500)
    g.get_by_role('button',name='Use dark colours').click(); g.wait_for_timeout(300); g.screenshot(path=S+'dark.png')
    g.get_by_role('link',name='Account').click(); g.get_by_label('Current password').fill('Banyan-tree-7'); g.get_by_label('New password').fill('Banyan-tree-8'); g.get_by_role('button',name='Change password').click(); expect(g.get_by_text('Password changed')).to_be_visible(); g.screenshot(path=S+'account.png')
    g.get_by_role('button',name='Sign out').click(); g.goto(U+'/app/people'); expect(g).to_have_url(U+'/login'); g.get_by_label('Email').fill('asha@example.com'); g.get_by_label('Password',exact=True).fill('wrong'); g.get_by_role('button',name='Sign in').click(); expect(g.get_by_role('alert')).to_contain_text('Invalid'); g.get_by_label('Password',exact=True).fill('Banyan-tree-8'); g.get_by_role('button',name='Sign in').click(); expect(g).to_have_url(U+'/app/people')


with sync_playwright() as p:
    b = p.chromium.launch(args=['--use-gl=swiftshader', '--enable-unsafe-swiftshader'])
    pages = []

    def page(w=1360, h=850, **options):
        g = b.new_context(viewport={'width': w, 'height': h}, **options).new_page()
        g.set_default_timeout(10_000)
        g.on('pageerror', lambda e: errors.append(f'page: {e}'))
        # 4xx answers are part of the journey (wrong password, third parent); 5xx never are
        g.on('response', lambda r: errors.append(f'{r.status} {r.request.method} {r.url}') if r.status >= 500 else None)
        g.on('console', lambda m: errors.append(f'console: {m.text}') if m.type == 'error' and 'status of 4' not in m.text else None)
        pages.append(g)
        return g

    try:
        (after_restart if '--after-restart' in sys.argv else journey)(page)
    except BaseException:
        for i, g in enumerate(pages):
            g.screenshot(path=f'{S}fail_{i}.png')
            print(f'--- page {i} {g.url}\n', g.locator('body').inner_text()[:1500])
        raise
    finally:
        print('browser errors:', errors)
if errors:
    sys.exit(1)
print('ALL OK')
