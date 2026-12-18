#!/usr/bin/env python3
"""ReBrowser device console. No network listener; transport is an authorized adb connection."""
import tkinter as tk
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from tkinter import filedialog, messagebox, simpledialog, ttk

from admin_client import (Client, ERRORS, ROLES, WATCH_MS, devices, load_key, new_key,
                          recover_root, save_key, validate_module)


class Console:
    def __init__(self, root):
        self.root = root
        self.watch = None
        self.watch_generation = 0
        root.title('ReAdmin  ·  ReBrowser 2')
        root.geometry('1070x720')
        root.minsize(920, 660)
        self.worker = ThreadPoolExecutor(max_workers=1)
        self.key = new_key()
        self.transport = tk.StringVar()
        self.status = tk.StringVar(value='默认使用仅在内存中的会话密钥。长期授权请先载入或保存密钥。')
        self.scope = tk.StringVar(value='all')
        self.modules = {}
        self.busy = False
        style = ttk.Style()
        style.theme_use('clam')
        style.configure('.', font=('sans', -15), background='#f5f4fa', foreground='#242138')
        style.configure('Treeview', rowheight=39, background='#ffffff', fieldbackground='#ffffff')
        style.map('Treeview', background=[('selected', '#6453bf')], foreground=[('selected', 'white')])
        style.configure('TButton', padding=(9, 6), width=0, borderwidth=0)
        style.configure('Rail.TButton', background='#302c46', foreground='#f4f1ff', anchor='w', padding=(14, 8))
        style.map('Rail.TButton', background=[('active', '#534885'), ('pressed', '#6352bc')])
        rail = tk.Frame(root, bg='#211e32', padx=16, pady=22)
        rail.pack(side='left', fill='y')
        tk.Label(rail, text='ReAdmin', fg='white', bg='#211e32', font=('sans', -28, 'bold')).pack(anchor='w', pady=10)
        self.device = ttk.Combobox(rail, width=14, textvariable=self.transport, state='readonly')
        self.device.pack(fill='x', pady=5)
        tk.Label(rail, text='ReBrowser  ·  GeckoView', font=('sans', -14), bg='#211e32', fg='#cfc5fc').pack(anchor='w', pady=(2, 14))
        for name, command in [('刷新设备', self.discover), ('打开设备端', lambda: self.run('open')),
                              ('载入私钥', self.load), ('保存加密私钥', self.save),
                              ('申请授权', lambda: self.run('request', name='ReAdmin')),
                              ('模块与资源', lambda: self.run('status')),
                              ('浏览环境', lambda: self.run('workspaces', target='browser')),
                              ('身份与授权', lambda: self.run('admins')),
                              ('操作审计', lambda: self.run('audit'))]:
            ttk.Button(rail, text=name, command=command, style='Rail.TButton').pack(fill='x', pady=3)
        body = ttk.Frame(root, padding=22)
        body.pack(fill='both', expand=True)
        header = ttk.Frame(body)
        header.pack(fill='x')
        ttk.Label(header, text='设备控制台', font=('sans', -26, 'bold')).pack(side='left')
        self.monitor = ttk.Button(header, text='实时诊断', command=self.toggle_monitor)
        self.monitor.pack(side='right')
        auth = ttk.Menubutton(header, text='登录方式')
        choices = tk.Menu(auth, tearoff=False)
        choices.add_command(label='用恢复口令登录根身份…', command=self.root_login)
        choices.add_command(label='申请机主临时授权 · 15 分钟', command=self.temporary_login)
        choices.add_command(label='切换到新会话密钥', command=self.fresh_identity)
        auth.configure(menu=choices)
        auth.pack(side='right', padx=8)
        self.identity = ttk.Label(body, foreground='#5744b5', wraplength=660)
        self.identity.pack(anchor='w', pady=12)
        self.grid = ttk.Treeview(body, show='headings', height=5, selectmode='browse')
        vertical = ttk.Scrollbar(body, orient='vertical', command=self.grid.yview)
        self.grid.configure(yscrollcommand=vertical.set)
        self.grid.pack(fill='both', expand=True, padx=(0, 16))
        vertical.place(in_=self.grid, relx=1, rely=0, relheight=1, anchor='nw')
        scroll = ttk.Scrollbar(body, orient='horizontal', command=self.grid.xview)
        scroll.pack(fill='x')
        self.grid.configure(xscrollcommand=scroll.set)
        self.grid.bind('<Double-1>', self.activate)
        controls = ttk.Frame(body)
        controls.pack(fill='x', pady=10)
        for label, op in [('暂停', 'pause'), ('恢复', 'resume'), ('释放', 'release'), ('脚本开关', 'javascript'), ('下载开关', 'downloads'), ('活跃页上限', 'limit')]:
            ttk.Button(controls, text=label, command=lambda op=op: self.module(op)).pack(side='left', padx=2)
        actions = ttk.Frame(body)
        actions.pack(fill='x')
        self.scopes = ttk.Combobox(actions, textvariable=self.scope, state='readonly', width=8, values=['all'])
        self.scopes.pack(side='left', padx=2)
        for role, label in zip((*ROLES, ''), ('授予观察', '授予运维', '授予开发', '撤销')):
            ttk.Button(actions, text=label, command=lambda role=role: self.grant(role)).pack(side='left', padx=3)
        ttk.Label(body, textvariable=self.status, wraplength=680, foreground='#5b556e').pack(anchor='w', pady=14)
        self.transport.trace_add('write', self.reset)
        self.reset()
        self.discover()

    def client(self):
        return Client(self.transport.get(), self.key)

    def reset(self, *_args):
        self.stop_monitor()
        self.identity.configure(text='本机公钥指纹   ' + self.client().fingerprint)
        self.grid.delete(*self.grid.get_children())
        self.modules = {}
        self.columns(['连接与授权'])
        for step in ('连接已配对的调试设备，然后刷新设备列表', '打开设备端，选择会话密钥或载入自己的私钥', '申请授权，并在手机上核对完整公钥指纹'):
            self.grid.insert('', 'end', values=[step])
        self.scope.set('all')
        self.scopes.configure(values=['all'])

    def discover(self):
        try:
            values = list(devices())
            selected = self.transport.get()
            self.device.configure(values=values)
            self.transport.set(selected if selected in values else values[0] if len(values) == 1 else '')
            if not values:
                self.status.set('未连接已授权的 ADB 设备')
            elif not self.transport.get():
                self.status.set('检测到多个 ADB 连接，请选择 transport ID。可用 readmin.py devices 查看序列号。')
            else:
                self.status.set('已选择 ADB 连接，长期授权前请先载入或保存密钥。')
        except ERRORS as error:
            self.status.set(str(error))

    def fresh_identity(self):
        self.key = new_key()
        self.reset()
        self.status.set('已切换到新会话密钥。原授权可在身份与授权中撤销。')

    def temporary_login(self):
        if self.busy or not self.transport.get():
            self.status.set('请先连接设备并等待当前请求结束')
            return
        if messagebox.askokcancel('机主临时授权', '切换到新的内存会话，原未保存的密钥将丢失。请在手机上核对指纹并认证。'):
            self.fresh_identity()
            self.run('request', name='ReAdmin 临时会话', temporary=True)

    def root_login(self):
        if self.busy or not self.transport.get():
            self.status.set('请先连接设备并等待当前请求结束')
            return
        phrase = simpledialog.askstring('根身份登录', '输入原 v2 恢复口令，仅在本机内存中恢复。\n将替换当前身份，请先保存仍需使用的密钥。', show='*')
        if phrase is None:
            return
        try:
            self.key = recover_root(phrase)
        except (ValueError, OSError) as error:
            self.status.set(str(error))
            return
        self.reset()
        self.run('request', name='ReAdmin 根身份')

    def save(self):
        path = filedialog.asksaveasfilename(defaultextension='.pem', title='保存至本机安全目录，不覆盖已有文件')
        if not path:
            return
        password = simpledialog.askstring('保护私钥', '新口令（至少 12 个字符）', show='*')
        if not password or len(password) < 12 or password != simpledialog.askstring('保护私钥', '再次输入口令', show='*'):
            return
        try:
            save_key(path, self.key, password)
            self.status.set('密钥已保存。请勿将私钥上传或交给其他管理员。')
        except (OSError, ValueError) as error:
            self.status.set(str(error))

    def load(self):
        path = filedialog.askopenfilename(title='载入本机 P-256 密钥')
        if not path:
            return
        try:
            self.key = load_key(path, lambda: simpledialog.askstring('打开私钥', '本机密钥口令', show='*'))
            self.reset()
            self.status.set('已切换签名身份')
        except ERRORS as error:
            self.status.set(str(error))

    def stop_monitor(self):
        self.watch_generation += 1
        if self.watch is not None:
            self.root.after_cancel(self.watch)
            self.watch = None
        self.monitor.configure(text='实时诊断')

    def toggle_monitor(self):
        if self.monitor.cget('text') == '停止诊断':
            self.stop_monitor()
            self.status.set('已停止刷新')
        elif not self.busy and self.transport.get():
            self.monitor.configure(text='停止诊断')
            self.run('diagnostics', target=self.scope.get())
        elif not self.transport.get():
            self.status.set('未连接设备，无法读取诊断')

    def run(self, op, **params):
        if self.busy:
            return
        if not self.transport.get():
            self.status.set('未连接设备。请打开无线调试并配对，然后刷新设备。')
            return
        if op != 'diagnostics':
            self.stop_monitor()
        generation = self.watch_generation
        client = self.client()
        self.busy = True
        if op != 'diagnostics' or self.watch is None:
            self.status.set('正在等待设备签名验证…')
        job = self.worker.submit(client.execute, op, **params)
        def completed():
            if not job.done():
                self.root.after(75, completed)
                return
            self.busy = False
            if generation != self.watch_generation:
                return
            current = self.client()
            if (client.transport, client.key) != (current.transport, current.key):
                self.status.set('已切换设备或身份，请重新查询')
                return
            try:
                data = job.result()
                self.display(data)
                if op == 'diagnostics':
                    self.watch = self.root.after(WATCH_MS, lambda: self.run('diagnostics', target=self.scope.get()))
            except ERRORS as error:
                if op == 'diagnostics':
                    self.stop_monitor()
                    self.grid.delete(*self.grid.get_children())
                self.status.set(str(error))
        self.root.after(60, completed)

    def display(self, data):
        self.grid.delete(*self.grid.get_children())
        if 'launched' in data:
            self.status.set('已发送启动请求。解锁后在手机上核对应用版本，再发起授权。')
            return
        if 'fingerprint' in data:
            mode = '临时最高权限' if data.get('temporary') else '长期根授权' if data.get('pinned') else '下属管理员'
            self.status.set(f'{mode} · 请在手机的 设置 → 设备管理 → 身份与授权 核对指纹并批准，再点模块与资源。申请 5 分钟内有效。')
            return
        self.status.set('已同步设备状态')
        if 'events' in data:
            self.columns(['时间', '模块', '诊断事件'])
            self.grid.column('诊断事件', width=245)
            for stamp, module, code in data['events']:
                clock = datetime.fromtimestamp(stamp / 1000).strftime('%H:%M:%S.%f')[:-3]
                self.grid.insert('', 'end', values=[clock, module, code])
            self.status.set(f"实时诊断 · {data['scope']} · {len(data['events'])} 条 · 最新在前 · 每 1.5 秒刷新")
        elif 'modules' in data:
            self.modules.update({x['id']: x for x in data['modules']})
            self.scopes.configure(values=['all', *self.modules])
            self.columns(['模块', '状态', '脚本', '下载', '资源策略'])
            for m in self.modules.values():
                policy = f"驻留 {data['limit']} 页" if m['id'] == 'browser' else '独立会话'
                self.grid.insert('', 'end', iid=m['id'], values=[m['name'], '允许' if m['enabled'] else '暂停',
                    '开' if m['javascript'] else '关', '开' if m['downloads'] else '关', policy])
            memory = f"  /  宿主 PID {data['pid']} · PSS {data['pssKB']/1024:.1f} MB" if 'pid' in data else ''
            role = {'DEVICE': '专属设备根权限', 'ROOT': '长期根权限', 'TEMP': '临时最高权限'}.get(data['role'], data['role'])
            remaining = f" · 剩余 {data['seconds']} 秒" if 'seconds' in data else ''
            self.status.set(f"{data['engine']} · {data['version']}  /  {role} · {data['scope']}{remaining}{memory}")
        elif 'tabs' in data:
            self.columns(['环境', '子页', '保留策略', '当前状态'])
            for tab in data['tabs']:
                self.grid.insert('', 'end', iid='tab:'+tab['key'], values=[tab['space'], tab['index'],
                    '临时' if tab['temporary'] else '持久', '当前' if tab['active'] else '已搁置' if tab['parked'] else '后台'])
            self.status.set('双击切换到指定子页。此处不显示网址、页面内容或登录信息。')
        elif 'queued' in data:
            self.status.set('切换请求已提交，点击浏览环境查看结果。')
        elif 'audit' in data:
            self.columns(['操作记录（最新在前）'])
            for line in data['audit']:
                self.grid.insert('', 'end', values=[line])
        else:
            self.columns(['身份', '范围', '公钥指纹'])
            self.grid.column('公钥指纹', width=455)
            for key in ['requests', 'admins']:
                for item in data[key]:
                    self.grid.insert('', 'end', iid=key+':'+item['id'], values=[item.get('role', '等待审批'), item.get('scope', '—'), item['id']])

    def columns(self, labels):
        self.grid.configure(columns=labels)
        for label in labels:
            self.grid.heading(label, text=label)
            self.grid.column(label, width=108, anchor='center')

    def activate(self, event):
        item = self.grid.identify_row(event.y)
        if item.startswith('tab:') and messagebox.askyesno('控制设备', '切换到选中的子页？'):
            self.run('activate', target='browser', key=item[4:])

    def grant(self, role):
        selected = self.grid.focus()
        if not selected.startswith('requests:' if role else 'admins:'):
            self.status.set('先在身份与授权中选择一条待审批申请或管理员记录')
            return
        key = selected.split(':')[1]
        if messagebox.askyesno('确认权限变更', f"{role or '撤销'} · {self.scope.get()}\n{key}"):
            if role:
                self.run('grant', role=role, target=self.scope.get(), id=key)
            else:
                self.run('revoke', id=key)

    def module(self, op):
        target = self.grid.focus()
        if target not in self.modules:
            self.status.set('请先刷新模块列表并选中目标')
            return
        try:
            validate_module(op, target)
        except ValueError as error:
            self.status.set(str(error))
            return
        params = {'target':target}
        if op in ('javascript','downloads'):
            params['value'] = not self.modules[target][op]
        if op=='limit':
            params['value']=simpledialog.askinteger('活跃页上限','1–8',minvalue=1,maxvalue=8)
            if params['value'] is None:
                return
        if messagebox.askyesno('确认设备操作',f'{op} · {target}  {params.get("value", "")}'):
            self.run(op, **params)


if __name__ == '__main__':
    window = tk.Tk()
    Console(window)
    window.mainloop()
