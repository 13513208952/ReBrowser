"""ReAdmin ADB transport, signing and key storage. No UI or background service."""
import base64
import hashlib
import json
import os
import re
import shutil
import subprocess
from pathlib import Path

from cryptography.exceptions import UnsupportedAlgorithm
from cryptography.hazmat.primitives import hashes, serialization as pem
from cryptography.hazmat.primitives.asymmetric import ec

HOME = Path(os.environ.get('REBROWSER_HOME', Path.home() / 'temp/re_outlook/rebrowser-next'))
ADB = shutil.which('adb') or str(Path(os.environ.get('ANDROID_HOME', HOME / 'sdk')) / 'platform-tools' / 'adb')
PACKAGE = 'io.rebrowser.next.gecko'
ERRORS = (OSError, RuntimeError, ValueError, UnsupportedAlgorithm)
MODULES = ('browser', 'mail', 'music', 'chat', 'rain')
ROLES = ('VIEW', 'OPERATOR', 'DEVELOPER')
WATCH_MS = 1500
ROOT_PUBLIC = Path(__file__).resolve().parents[1] / 'admin/src/main/res/raw/admin_root.der'


def recover_root(phrase):
    if not phrase:
        raise ValueError('请输入原根密钥恢复口令')
    # v2 recovery format: exact UTF-8 input; never trim or normalize.
    seed = hashlib.scrypt(phrase.encode('utf-8'), salt=b'ReBrowser administrator root v2 | ECDSA P-256',
                          n=131072, r=8, p=1, dklen=64, maxmem=256 * 1024 * 1024)
    order = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551
    key = ec.derive_private_key(1 + int.from_bytes(seed, 'big') % (order - 1), ec.SECP256R1())
    if key.public_key().public_bytes(pem.Encoding.DER, pem.PublicFormat.SubjectPublicKeyInfo) != ROOT_PUBLIC.read_bytes():
        raise ValueError('恢复口令与预置根公钥不匹配，未切换身份')
    return key


def encode(value):
    return base64.urlsafe_b64encode(value).rstrip(b'=').decode('ascii')


def new_key():
    return ec.generate_private_key(ec.SECP256R1())


def load_key(path, prompt):
    data = Path(path).read_bytes()
    password = None
    if b'ENCRYPTED' in data:
        phrase = prompt()
        if not phrase:
            raise ValueError('需要私钥口令')
        password = phrase.encode()
    try:
        key = pem.load_pem_private_key(data, password)
    except TypeError as error:
        raise ValueError('密钥或保护口令格式不正确') from error
    if not isinstance(key, ec.EllipticCurvePrivateKey) or key.curve.name != 'secp256r1':
        raise ValueError('仅支持 P-256')
    return key


def save_key(path, key, password):
    if len(password) < 12:
        raise ValueError('私钥保护口令至少 12 个字符')
    data = key.private_bytes(pem.Encoding.PEM, pem.PrivateFormat.PKCS8, pem.BestAvailableEncryption(password.encode()))
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_EXCL | os.O_CREAT, 0o600), 'wb') as output:
        output.write(data)


def adb(*args):
    # ADB shell must not consume later commands from a piped management session.
    try:
        result = subprocess.run([ADB, *args], stdin=subprocess.DEVNULL, text=True,
                                capture_output=True, timeout=12, check=False)
    except subprocess.TimeoutExpired as error:
        raise RuntimeError('ADB 超时，操作结果未知，请查询状态后再决定是否重试') from error
    if 'Could not find provider:' in result.stderr:
        raise RuntimeError('设备当前无法访问控制服务。请解锁并打开对应版本，确认没有被系统冻结。')
    if result.returncode or (not result.stdout.strip() and result.stderr.strip()):
        raise RuntimeError(result.stderr.strip() or result.stdout.strip())
    return result.stdout


def devices():
    result = {}
    for line in adb('devices', '-l').splitlines():
        match = re.fullmatch(r'(.+?)\s+device\s+.*?transport_id:(\d+)\s*', line)
        if match:
            result[match[2]] = match[1]
    return result


def select_transport(transport=None, serial=None):
    available = devices()
    if transport is not None:
        if transport not in available:
            raise ValueError('指定的 ADB transport 不在线，请运行 devices')
        return transport
    matches = [tid for tid, name in available.items() if serial is None or name == serial]
    if not matches:
        raise ValueError('未找到匹配的已授权 ADB 设备，请运行 devices')
    if len(matches) > 1:
        raise ValueError('存在多个 ADB 连接，请用 -t 指定 transport ID')
    return matches[0]


def validate_module(op, target):
    if target not in MODULES:
        raise ValueError('未知模块')
    if op == 'limit' and target != 'browser':
        raise ValueError('驻留子页上限仅适用于 ReBrowser。')


class Client:
    def __init__(self, transport, key=None):
        self.transport = transport
        self.key = key
        if key is not None:
            self.der = key.public_key().public_bytes(pem.Encoding.DER, pem.PublicFormat.SubjectPublicKeyInfo)
            self.fingerprint = encode(hashlib.sha256(self.der).digest())

    def call(self, method, *args):
        out = adb('-t', self.transport, 'shell', 'content', 'call', '--uri',
                  'content://' + PACKAGE + '.control', '--method', method, *args)
        data = re.search(r'reply=([\w-]+)', out)
        if not data:
            raise RuntimeError(out.strip()[:400] or '请检查是否已安装 GeckoView 版并连接调试设备')
        reply = json.loads(base64.urlsafe_b64decode(data[1] + '==='))
        if not isinstance(reply, dict):
            raise ValueError('设备响应格式无效')
        return reply

    def execute(self, op, **options):
        if op == 'open':
            output = adb('-t', self.transport, 'shell', 'am', 'start', '-n', PACKAGE+'/io.rebrowser.Browser')
            if 'Error' in output:
                raise RuntimeError(output)
            return {'launched': True}
        if op == 'binding':
            return self.call('binding')
        if self.key is None:
            raise ValueError('请指定 --root、--key 或进入 shell 使用内存会话')
        if op in ('pause', 'resume', 'release', 'javascript', 'downloads', 'limit'):
            validate_module(op, options['target'])
        nonce = self.call('challenge').get('nonce')
        if not isinstance(nonce, str) or not re.fullmatch(r'[a-zA-Z0-9_.-]{10,150}', nonce):
            raise ValueError('无效挑战')
        payload = encode(json.dumps({'op': op, **options}, separators=(',', ':')).encode())
        signature = self.key.sign(f'ReBrowser/2\n{nonce}\n{payload}'.encode(), ec.ECDSA(hashes.SHA256()))
        data = self.call('signed', '--arg', ':'.join([nonce, payload, encode(self.der), encode(signature)]))
        if op == 'diagnostics' and 'events' not in data:
            raise ValueError('设备未返回诊断数据')
        return data
