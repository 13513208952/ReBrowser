#!/usr/bin/env python3
"""ReAdmin: ReBrowser 管理终端。需要 Python 3、cryptography 和已授权的 ADB。"""
import argparse
import getpass
import json
import os
import re
import shlex
import sys
import time
import warnings

from admin_client import (Client, ERRORS, MODULES, ROLES, WATCH_MS, devices, load_key,
                          new_key, recover_root, save_key, select_transport)


def fingerprint(value):
    if not re.fullmatch(r'[A-Za-z0-9_-]{43}', value):
        raise argparse.ArgumentTypeError('需要完整的 43 位公钥指纹')
    return value


def parser(session=False):
    cli = argparse.ArgumentParser(
        prog='readmin' if session else None, description=__doc__, allow_abbrev=False,
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog='''结果为 JSON，每行一条。失败返回非零状态，错误写入 stderr。写命令直接执行。
机主认证只在手机端进行。授权申请有效期 5 分钟，批准前请核对完整指纹。
指纹以 - 开头时，请在位置参数前加 --，例如 revoke -- -...。
''' + ('' if session else '''
示例（设备 ID 以 devices 输出为准）：
  %(prog)s -t 7 --root shell                  # 只输入一次口令，随后可连续执行命令
  %(prog)s -t 7 --root diagnostics music --watch
  %(prog)s keygen ~/developer.pem
  %(prog)s -t 7 --key ~/developer.pem request --name music-dev
  %(prog)s -t 7 --root grant DEVELOPER music 指纹
  %(prog)s -t 7 shell                         # 内存会话，输入 temporary 申请临时权限
'''))
    if not session:
        device = cli.add_mutually_exclusive_group()
        device.add_argument('-t', '--transport', help='ADB transport ID')
        device.add_argument('-s', '--serial', help='ADB 序列号，默认读取 ANDROID_SERIAL')
        identity = cli.add_mutually_exclusive_group()
        identity.add_argument('--root', action='store_true', help='在本机隐藏输入根恢复口令')
        identity.add_argument('--key', metavar='FILE', help='载入 P-256 PEM 私钥')
        cli.add_argument('--passphrase-fd', type=int, metavar='N', help='从指定文件描述符读取一行 UTF-8 解密或恢复口令，供自动化使用')
    commands = cli.add_subparsers(dest='op', required=True, metavar='COMMAND')

    def command(name, description):
        return commands.add_parser(name, help=description, description=description, allow_abbrev=False)

    if session:
        command('temporary', '换用全新内存密钥并申请 15 分钟机主授权')
        command('new', '换用全新内存密钥（未保存的旧密钥将丢失）')
        command('root', '用恢复口令切换到根身份')
        command('load', '切换本机签名密钥').add_argument('file')
        command('exit', '退出并释放内存会话')
    else:
        command('devices', '列出已授权的 ADB 连接')
        command('keygen', '生成新下属管理员密钥，加密保存，不覆盖现有文件').add_argument('file')
        command('shell', '交互或逐行批处理；不指定身份则生成内存密钥。输入 help 查看命令')
    command('fingerprint', '显示本地签名身份指纹')
    command('save', '将当前私钥加密另存为 PEM，不覆盖现有文件').add_argument('file')
    command('open', '打开手机端 ReBrowser')
    command('binding', '查询设备绑定、指定设备标识和预置根指纹（仅调试包）')
    command('request', '申请长期授权，已授权时返回状态').add_argument('--name', default='ReAdmin CLI')
    scopes = ('all', *MODULES)
    for op, label in [('status', '身份、模块、资源状态'), ('diagnostics', '读取分阶段诊断事件')]:
        cmd = command(op, label)
        cmd.add_argument('target', nargs='?', choices=scopes, default='all')
        if op == 'diagnostics':
            cmd.add_argument('--watch', action='store_true', help='每 1.5 秒读取一次快照，Ctrl+C 停止')
    player = command('player', 'ReMusic 原生播放器；seek 以毫秒为单位，select 使用从 1 开始的队列序号')
    player.set_defaults(target='music')
    player.add_argument('action', choices=('state', 'play', 'pause', 'next', 'previous', 'stop', 'seek', 'select', 'repeat', 'refresh'))
    player.add_argument('value', nargs='?', type=int)
    command('workspaces', '列出浏览环境与标签标识').set_defaults(target='browser')
    activate = command('activate', '切换到 workspaces 返回的标签 key')
    activate.set_defaults(target='browser')
    activate.add_argument('key')
    command('admins', '查看申请和已授权身份')
    command('audit', '查看操作审计')
    grant = command('grant', '批准下属申请：角色 范围 指纹')
    grant.add_argument('role', type=str.upper, choices=ROLES)
    grant.add_argument('target', choices=scopes)
    grant.add_argument('id', type=fingerprint)
    command('revoke', '撤销指定的非根身份').add_argument('id', type=fingerprint)
    for op, label in [('pause', '暂停模块'), ('resume', '恢复模块'), ('release', '释放模块会话'),
                      ('javascript', '设置脚本开关'), ('downloads', '设置下载开关')]:
        cmd = command(op, label)
        cmd.add_argument('target', choices=MODULES)
        if op in ('javascript', 'downloads'):
            cmd.add_argument('value', choices=('on', 'off'))
    limit = command('limit', '设置浏览器驻留子页上限')
    limit.set_defaults(target='browser')
    limit.add_argument('value', choices=range(1, 9), type=int)
    return cli


def secret(prompt, fd=None):
    if fd is not None:
        if fd < 0 or os.isatty(fd):
            raise ValueError('口令描述符必须指向非终端输入')
        with os.fdopen(os.dup(fd), 'rb', buffering=0) as stream:
            line = stream.readline().removesuffix(b'\n').removesuffix(b'\r')
        if not line:
            raise ValueError('口令为空')
        return line.decode('utf-8')
    # Never fall back to echoing a secret or consuming the next batch command.
    with warnings.catch_warnings():
        warnings.simplefilter('error', getpass.GetPassWarning)
        try:
            return getpass.getpass(prompt)
        except (getpass.GetPassWarning, EOFError) as error:
            raise ValueError('需要可隐藏输入的本地终端') from error


def identity(root, path, fd=None):
    if root:
        return recover_root(secret('根恢复口令：', fd))
    if path:
        return load_key(path, lambda: secret('私钥口令：', fd))
    return new_key()


def emit(data):
    print(json.dumps(data, ensure_ascii=False, separators=(',', ':')), flush=True)


def run(client, op, **params):
    if op in ('save', 'keygen', 'fingerprint'):
        if op != 'fingerprint':
            password = secret('新私钥保护口令（至少 12 个字符）：')
            if password != secret('再次输入：'):
                raise ValueError('两次口令不一致')
            save_key(params['file'], client.key, password)
        emit({'fingerprint': client.fingerprint})
        return
    watch = params.pop('watch', False)
    if op == 'player':
        needs_value = params['action'] in ('seek', 'select')
        if needs_value != (params['value'] is not None):
            raise ValueError('仅 seek 和 select 需要一个整数参数')
    if op in ('javascript', 'downloads'):
        params['value'] = params['value'] == 'on'
    while True:
        emit(client.execute(op, **params))
        if not watch:
            return
        time.sleep(WATCH_MS / 1000)


def shell(client):
    interactive = sys.stdin.isatty()
    commands = parser(session=True)
    if interactive:
        print(f'ADB {client.transport} · {client.fingerprint} · help 查看命令，exit 退出', file=sys.stderr)
    while True:
        try:
            if interactive:
                print('readmin> ', end='', file=sys.stderr, flush=True)
            line = sys.stdin.readline()
            if not line:
                return
            args = shlex.split(line, comments=True)
            if not args:
                continue
            if args == ['help']:
                commands.print_help()
                continue
            cmd = commands.parse_args(args)
            if cmd.op == 'exit':
                return
            if cmd.op in ('root', 'load', 'new', 'temporary'):
                key = identity(cmd.op == 'root', getattr(cmd, 'file', None))
                client = Client(client.transport, key)
                if cmd.op == 'temporary':
                    run(client, 'request', name='ReAdmin CLI 临时会话', temporary=True)
                else:
                    run(client, 'fingerprint')
            else:
                run(client, **vars(cmd))
        except SystemExit as error:
            if error.code and not interactive:
                raise
        except KeyboardInterrupt:
            if not interactive:
                raise
            print(file=sys.stderr)
        except ERRORS as error:
            if not interactive:
                raise
            print(error, file=sys.stderr)


def main():
    cli = parser()
    options = vars(cli.parse_args())
    root, path = options.pop('root'), options.pop('key')
    fd = options.pop('passphrase_fd')
    transport, serial = options.pop('transport'), options.pop('serial')
    op = options.pop('op')
    if fd is not None and not (root or path):
        cli.error('--passphrase-fd 需要 --root 或 --key')
    if op == 'devices':
        emit({'devices': [{'transport': tid, 'serial': name} for tid, name in devices().items()]})
        return
    if op == 'keygen' and (root or path):
        cli.error('keygen 生成新身份；另存已有密钥请用 save')
    if op not in ('keygen', 'shell', 'binding', 'open') and not (root or path):
        cli.error('请指定 --root、--key 或使用 shell 内存会话')
    if op not in ('fingerprint', 'save', 'keygen'):
        if transport is None and serial is None:
            serial = os.getenv('ANDROID_SERIAL') or None
        transport = select_transport(transport, serial)
    key = None if op in ('binding', 'open') else identity(root, path, fd)
    client = Client(transport, key)
    if op == 'shell':
        shell(client)
    else:
        run(client, op, **options)


if __name__ == '__main__':
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except ERRORS as error:
        sys.exit(str(error))
