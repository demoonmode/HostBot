"""
HostBot by FunDown — bot wrapper inside Termux.

HostBot puts the bot files into ~/hostbot/<id>/code and runs:
    python ~/hostbot/wrap.py <id> <run> - <port> <script> <packages>
The wrapper installs missing libraries (requirements.txt and imports), runs the bot
and sends the log, heartbeat and exit code back to HostBot (127.0.0.1, authorised by the run token).
If HostBot says this run is no longer current (stopped or restarted), the wrapper stops the bot itself.
"""
import ast
import codecs
import hashlib
import importlib.util
import json
import os
import signal
import subprocess
import sys
import threading
import time
import urllib.request

BOT_ID, RUN, _UNUSED, PORT, SCRIPT = sys.argv[1:6]  # 3rd arg was the plugin key, no longer needed
# split on whitespace only: commas belong to version specifiers like "aiogram>=3,<4"
EXTRA = (sys.argv[6] if len(sys.argv) > 6 else "").split()
BASE = os.path.join(os.path.expanduser("~"), "hostbot", BOT_ID)
BOT_DIR = os.path.join(BASE, "code")
PIDF, CHILDF = os.path.join(BASE, "wrap.pid"), os.path.join(BASE, "child.pid")
REQ_STAMP = os.path.join(BASE, "requirements.ok")
MAX_BUF = 512 * 1024  # log kept in memory while HostBot is unreachable

IMPORT_TO_PYPI = {
    "bs4": "beautifulsoup4", "PIL": "Pillow", "cv2": "opencv-python", "yaml": "PyYAML",
    "dotenv": "python-dotenv", "telebot": "pyTelegramBotAPI", "telegram": "python-telegram-bot",
    "Crypto": "pycryptodome", "Cryptodome": "pycryptodomex", "jwt": "PyJWT", "dateutil": "python-dateutil",
    "gtts": "gTTS", "yt_dlp": "yt-dlp[default]", "youtube_dl": "youtube-dl", "docx": "python-docx",
    "fitz": "PyMuPDF", "socks": "PySocks", "sqlalchemy": "SQLAlchemy", "flask": "Flask",
    "websocket": "websocket-client", "deep_translator": "deep-translator", "apscheduler": "APScheduler",
    "dns": "dnspython", "tgcrypto": "TgCrypto", "sklearn": "scikit-learn", "attr": "attrs",
    "nacl": "PyNaCl", "speech_recognition": "SpeechRecognition", "magic": "python-magic",
    "googleapiclient": "google-api-python-client", "discord": "discord.py", "serial": "pyserial",
}

# Names people use for their own modules; never installed from PyPI
LOCAL_NAMES = {
    "config", "configs", "settings", "utils", "util", "helpers", "helper", "database", "db", "keyboards", "keyboard",
    "handlers", "handler", "states", "models", "middlewares", "filters", "services", "texts", "messages", "loader",
    "data", "misc", "app", "bot", "main", "core", "lib", "tools", "constants", "commands", "routers", "functions",
    "admin", "markups", "buttons", "strings", "lang", "locales", "api", "parser", "scheduler", "storage", "common",
}

buf, lock, child = [], threading.Lock(), None
buf_size = 0


def api(path, data=b"", extra="", timeout=5):
    """POST to HostBot. Returns the response body (bytes) or None if HostBot can't be reached."""
    url = "http://127.0.0.1:%s/api/%s/%s?run=%s%s" % (PORT, path, BOT_ID, RUN, extra)
    req = urllib.request.Request(url, data=data, method="POST")
    try:
        return urllib.request.urlopen(req, timeout=timeout).read() or b"{}"
    except Exception:
        return None


def rejected(body):
    """True when HostBot answered and said this run is not current any more."""
    if body is None:
        return False
    try:
        return json.loads(body.decode("utf-8", "replace")).get("ok") is False
    except Exception:
        return False


RU = os.environ.get("HB_LANG", "ru") == "ru"


def tr(ru, en):
    return ru if RU else en


def out(s):
    global buf_size
    with lock:
        buf.append(s)
        buf_size += len(s)
        if buf_size > MAX_BUF:
            # HostBot has been unreachable for a long time: keep the newest part only
            text = "".join(buf)[-MAX_BUF // 2:]
            buf[:] = ["[Termux] ...\n", text]
            buf_size = len(text)


def sender():
    global buf_size
    last_alive = 0
    strikes = 0
    while True:
        time.sleep(0.7)
        with lock:
            chunk = "".join(buf)
            buf.clear()
            buf_size = 0
        verdicts = []
        if chunk:
            body = api("tlog", chunk.encode("utf-8", "replace"))
            if body is None:
                with lock:
                    buf.insert(0, chunk)
                    buf_size += len(chunk)
            verdicts.append(rejected(body))
        if time.time() - last_alive > 8:
            verdicts.append(rejected(api("talive", b"", "&pid=%d" % os.getpid())))
            last_alive = time.time()
        if verdicts:
            strikes = strikes + 1 if any(verdicts) else 0
        if strikes >= 2:
            # this run was stopped or replaced in HostBot: don't leave an orphan bot running
            stop()


def feeder():
    """Long-polls HostBot for text typed in the app and writes it to the bot's stdin (for input())."""
    while child is not None and child.poll() is None:
        body = api("tin", b"", timeout=30)
        if body is None:
            time.sleep(3)
            continue
        try:
            data = json.loads(body.decode("utf-8", "replace"))
        except Exception:
            data = {}
        if not data.get("ok"):
            return  # another run took over
        text = data.get("input") or ""
        if text and child.poll() is None:
            try:
                child.stdin.write(text.encode("utf-8"))
                child.stdin.flush()
            except Exception:
                return


def other_wrappers():
    """True if another bot's wrapper is running in Termux."""
    me = os.getpid()
    for name in os.listdir("/proc"):
        if not name.isdigit() or int(name) == me:
            continue
        try:
            cmd = open("/proc/%s/cmdline" % name, "rb").read()
        except Exception:
            continue
        if b"hostbot/wrap.py" in cmd:
            return True
    return False


def finish(code):
    deadline = time.time() + 4
    while buf and time.time() < deadline and threading.current_thread() is threading.main_thread():
        time.sleep(0.3)
    api("texit", b"", "&code=%d" % code)
    for f, pid in ((PIDF, os.getpid()), (CHILDF, child.pid if child else -1)):
        try:
            if int(open(f).read().strip()) == pid:
                os.remove(f)
        except Exception:
            pass
    # the last bot is gone: let Android sleep again (otherwise the wake lock drains the battery)
    try:
        if not other_wrappers():
            subprocess.call(["termux-wake-unlock"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
    except Exception:
        pass
    os._exit(0)


def stop(*_):
    if child and child.poll() is None:
        try:
            os.killpg(child.pid, signal.SIGTERM)
            child.wait(4)
        except Exception:
            try:
                os.killpg(child.pid, signal.SIGKILL)
            except Exception:
                pass
    finish(-15)


def is_python(pid):
    """The pid still belongs to a Python process (pids get reused by other programs)."""
    try:
        return b"python" in open("/proc/%d/cmdline" % pid, "rb").read()
    except Exception:
        return False


def kill_previous():
    """Stop previous copies of this bot (otherwise Telegram answers 409 Conflict): by pid files and processes."""
    killed = False
    for f, group in ((CHILDF, True), (PIDF, False)):
        try:
            pid = int(open(f).read().strip())
            if pid != os.getpid() and is_python(pid):
                (os.killpg if group else os.kill)(pid, signal.SIGTERM)
                killed = True
        except Exception:
            pass
    me, parent = os.getpid(), os.getppid()
    marker = ("wrap.py\0%s\0" % BOT_ID).encode()
    for name in os.listdir("/proc"):
        if not name.isdigit() or int(name) in (me, parent):
            continue
        try:
            cmd = open("/proc/%s/cmdline" % name, "rb").read()
            try:
                cwd = os.readlink("/proc/%s/cwd" % name)
            except OSError:
                cwd = ""
            if marker in cmd or (cwd == BOT_DIR and b"python" in cmd):
                os.kill(int(name), signal.SIGTERM)
                killed = True
        except Exception:
            pass
    if killed:
        out(tr("[Termux] Остановил прошлую копию этого бота\n", "[Termux] Stopped a previous copy of this bot\n"))
        time.sleep(2)


def missing_packages():
    """Third-party modules from imports that are missing in Termux."""
    imports, local = set(), set()
    for root, dirs, files in os.walk(BOT_DIR):
        dirs[:] = [d for d in dirs if d not in ("__pycache__", ".git", "venv")]
        if root == BOT_DIR:
            local |= set(dirs)
        for fn in files:
            if not fn.endswith(".py"):
                continue
            if root == BOT_DIR:
                local.add(fn[:-3])
            try:
                tree = ast.parse(open(os.path.join(root, fn), encoding="utf-8", errors="replace").read())
            except SyntaxError as e:
                out(tr("[Termux] ⚠ Ошибка в коде %s, строка %s\n", "[Termux] ⚠ Code error in %s, line %s\n") % (fn, e.lineno))
                continue
            for node in ast.walk(tree):
                if isinstance(node, ast.Import):
                    imports |= {a.name.split(".")[0] for a in node.names}
                elif isinstance(node, ast.ImportFrom) and node.level == 0 and node.module:
                    imports.add(node.module.split(".")[0])
    need = []
    for mod in sorted(imports):
        if mod in local or mod.startswith("_") or mod in sys.stdlib_module_names:
            continue
        if mod in LOCAL_NAMES:
            # a forgotten file of the bot, not a PyPI package: installing it would pull a stranger's package
            out(tr("[Termux] ⚠ Нет файла %s.py (или папки %s) — прикрепи его в HostBot\n",
                   "[Termux] ⚠ Missing file %s.py (or folder %s) — attach it in HostBot\n") % (mod, mod))
            continue
        try:
            if importlib.util.find_spec(mod) is not None:
                continue
        except Exception:
            pass
        need.append(IMPORT_TO_PYPI.get(mod, mod))
    return need


def pip(args):
    out("[Termux] pip install %s…\n" % " ".join(args))
    p = subprocess.Popen([sys.executable, "-m", "pip", "install", "--disable-pip-version-check", "-q"] + args,
                         cwd=BOT_DIR, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    seen = []
    for line in p.stdout:
        out(line)
        seen.append(line)
    if p.wait() == 0:
        return True
    text = "".join(seen)
    if "pip._internal" in text or "No module named 'pip" in text:
        out(tr("[Termux] ✗ В Termux сломан pip. Выполни: ", "[Termux] ✗ pip is broken in Termux. Run: ") + "pkg upgrade -y && pkg reinstall -y python-pip\n")
    elif "Rust" in text or "cargo" in text:
        out(tr("[Termux] ⚠ Для этой библиотеки нужен Rust. Выполни: ", "[Termux] ⚠ This library needs Rust. Run: ") + "pkg install -y rust\n")
    elif "clang" in text or "gcc" in text or "compiler" in text:
        out(tr("[Termux] ⚠ Нужен компилятор. Выполни: ", "[Termux] ⚠ A compiler is needed. Run: ") + "pkg install -y clang make pkg-config\n")
    else:
        out(tr("[Termux] ⚠ pip не смог поставить часть пакетов. Попробуй: pkg install python-<имя>\n", "[Termux] ⚠ pip couldn't install some packages. Try: pkg install python-<name>\n"))
    return False


signal.signal(signal.SIGTERM, stop)
signal.signal(signal.SIGINT, stop)
threading.Thread(target=sender, daemon=True).start()
kill_previous()
open(PIDF, "w").write(str(os.getpid()))
try:  # keep Android from putting Termux to sleep while the bot runs
    subprocess.call(["termux-wake-lock"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
except Exception:
    pass
out("[Termux] Python %s\n" % sys.version.split()[0])

def requirements_stamp():
    """Hash of requirements.txt + Python version: pip runs only when it changes."""
    try:
        data = open(os.path.join(BOT_DIR, "requirements.txt"), "rb").read()
    except OSError:
        return None
    return hashlib.sha256(data + sys.version.encode()).hexdigest()


stamp = requirements_stamp()
if stamp:
    try:
        done = open(REQ_STAMP).read().strip() == stamp
    except OSError:
        done = False
    if not done and pip(["-r", "requirements.txt"]):
        try:
            open(REQ_STAMP, "w").write(stamp)
        except OSError:
            pass
need = sorted(set(missing_packages()) | set(EXTRA))
if need:
    pip(need)

token = os.environ.get("HB_TOKEN", "")
env = dict(os.environ, BOT_TOKEN=token, TOKEN=token, TELEGRAM_BOT_TOKEN=token, PYTHONUNBUFFERED="1")
out(tr("[Termux] Запускаю %s\n", "[Termux] Starting %s\n") % SCRIPT)
child = subprocess.Popen([sys.executable, "-u", SCRIPT], cwd=BOT_DIR, env=env, stdout=subprocess.PIPE,
                         stderr=subprocess.STDOUT, stdin=subprocess.PIPE, start_new_session=True)
open(CHILDF, "w").write(str(child.pid))
threading.Thread(target=feeder, daemon=True).start()
# Read in chunks, not lines: an input() prompt has no newline and must show up right away
decoder = codecs.getincrementaldecoder("utf-8")("replace")
fd = child.stdout.fileno()
while True:
    data = os.read(fd, 4096)
    if not data:
        break
    out(decoder.decode(data))
out(decoder.decode(b"", final=True))
code = child.wait()
out(tr("[Termux] Бот завершился (код %d)\n", "[Termux] Bot exited (code %d)\n") % code)
finish(code)
