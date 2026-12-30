"""Moves inline English into string resources.

Code is written as tr("Text %s", arg), context.tr("Text"), trn("%d day", "%d days", n) and trId("Text").
This script gives each text a key, writes res/values/strings.xml, and rewrites the calls. It can be run again at any time.
"""
import hashlib, pathlib, re, sys
from xml.sax.saxutils import escape, unescape

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/kotlin"
RES = ROOT / "app/src/main/res"
PKG = "io.github.arnavdugad.healthvault"

def xml(s):
    s = escape(s).replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    return "\\" + s if s[:1] in "@?" else s
def unxml(s):
    s = re.sub(r"\\n", "\n", s); s = re.sub(r"\\(.)", r"\1", s); return unescape(s)
def numbered(s):
    # "%s of %s" needs "%1$s of %2$s", which Android asks for.
    if re.search(r"%(\d\$)?[sd]", s) and re.search(r"%(?!(\d\$)?[sd]|%)", s.replace("%%", "")): sys.exit(f"A lone percent sign next to a placeholder crashes; pass it with the argument: {s}")
    if len(re.findall(r"%[sd]", s)) < 2: return s
    n = [0]
    def f(m): n[0] += 1; return f"%{n[0]}${m.group(1)}"
    return re.sub(r"%([sd])", f, s)

def load(path):
    if not path.exists(): return {}, {}
    t = path.read_text(encoding="utf-8")
    s = {unxml(v): k for k, v in re.findall(r'<string name="([^"]+)"[^>]*>(.*?)</string>', t, re.S)}
    p = {}
    for k, body in re.findall(r'<plurals name="([^"]+)">(.*?)</plurals>', t, re.S):
        q = dict(re.findall(r'<item quantity="(\w+)">(.*?)</item>', body, re.S)); p[(unxml(q["one"]), unxml(q["other"]))] = k
    return s, p

RESERVED = set("selected abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for goto if implements import in instanceof int interface is long native new null object package private protected public return short static strictfp super switch synchronized this throw throws transient true false try typealias val var void volatile when while fun as".split())

strings, plurals = load(RES / "values/strings.xml")
def key(text, table, id_):
    if id_ in table: return table[id_]
    words = re.findall(r"[a-z0-9]+", re.sub(r"%(\d\$)?[sd]", " ", text.lower().replace("'", "").replace("’", "")))
    k = "_".join(words)[:44].strip("_") or "text"
    if k[0].isdigit(): k = "n" + k
    if k in table.values() or k in RESERVED: k += "_" + hashlib.sha1(text.encode()).hexdigest()[:4]
    table[id_] = k
    return k

LIT = r'"((?:[^"\\]|\\.)*)"'
def text_of(lit):
    if re.search(r"(?<!\\)\$[a-zA-Z{]", lit): sys.exit(f"Template inside a translatable text: {lit}")
    return lit.replace('\\"', '"').replace("\\n", "\n").replace("\\$", "$").replace("\\\\", "\\")
def close(s, i):
    depth = 1; q = False
    while depth:
        c = s[i]
        if q:
            if c == "\\": i += 1
            elif c == '"': q = False
        elif c == '"': q = True
        elif c in "([{": depth += 1
        elif c in ")]}": depth -= 1
        i += 1
    return i - 1
def split(s):
    out, depth, q, a, i = [], 0, False, 0, 0
    while i < len(s):
        c = s[i]
        if q:
            if c == "\\": i += 1
            elif c == '"': q = False
        elif c == '"': q = True
        elif c in "([{": depth += 1
        elif c in ")]}": depth -= 1
        elif c == "," and depth == 0: out.append(s[a:i]); a = i + 1
        i += 1
    out.append(s[a:]); return [x.strip() for x in out if x.strip()]

for f in SRC.rglob("*.kt"):
    s = o = f.read_text(encoding="utf-8")
    s = re.sub(r"\btrId\(" + LIT + r"\)", lambda m: "R.string." + key(text_of(m[1]), strings, numbered(text_of(m[1]))), s)
    while m := re.search(r"(\.)?\btrn\(" + LIT + r"\s*,\s*" + LIT + r"\s*,", s):
        e = close(s, m.end()); a = split(s[m.end():e]); one, many = numbered(text_of(m[2])), numbered(text_of(m[3]))
        k = key(many, plurals, (one, many)); call = f"R.plurals.{k}, " + ", ".join([a[0]] + a)
        s = s[:m.start()] + (f".resources.getQuantityString({call}" if m[1] else f"pluralStringResource({call}") + s[e:]
    s = re.sub(r"(\.)?\btr\(" + LIT, lambda m: (".getString(" if m[1] else "stringResource(") + "R.string." + key(text_of(m[2]), strings, numbered(text_of(m[2]))), s)
    s = re.sub(r"import " + re.escape(PKG) + r"\.ui\.trn?(Id)?\n", "", s)
    if s != o:
        s = re.sub(r"import " + re.escape(PKG) + r"\.ui\.trn?(Id)?\n", "", s)
        want = [x for x, t in ((f"{PKG}.R", r"\bR\."), ("androidx.compose.ui.res.stringResource", r"\bstringResource\("), ("androidx.compose.ui.res.pluralStringResource", r"\bpluralStringResource\(")) if re.search(t, s) and f"import {x}\n" not in s]
        if re.search(r"^package " + re.escape(PKG) + r"$", s, re.M): want = [w for w in want if not w.endswith(".R")]
        if want: s = re.sub(r"(^package .*\n)\n?", lambda m: m[1] + "\n" + "".join(f"import {w}\n" for w in want), s, count=1, flags=re.M)
        f.write_text(s, encoding="utf-8", newline="\n")

used = " ".join(f.read_text(encoding="utf-8") for d in (SRC, ROOT / "app/src/androidTest", ROOT / "app/src/main/AndroidManifest.xml", RES / "xml") for f in ([d] if d.is_file() else d.rglob("*.*") if d.exists() else []))
names = set(re.findall(r"(?:R\.(?:string|plurals)\.|@string/)(\w+)", used)) | {"app_name"}
strings.setdefault("HealthVault", "app_name")
strings = {t: k for t, k in strings.items() if k in names}; plurals = {t: k for t, k in plurals.items() if k in names}

def write(path, look):
    out = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Written by tools/strings.py. -->", "<resources>"]
    for t, k in sorted(strings.items(), key=lambda x: x[1]):
        v = look(t)
        if v is not None: out.append(f'    <string name="{k}"' + (' translatable="false"' if k == "app_name" else "") + f">{xml(v)}</string>")
    for (one, many), k in sorted(plurals.items(), key=lambda x: x[1]):
        v = look(one + "|" + many)
        if v is not None: a, b = v.split("|", 1); out.append(f'    <plurals name="{k}">\n        <item quantity="one">{xml(a)}</item>\n        <item quantity="other">{xml(b)}</item>\n    </plurals>')
    path.write_text("\n".join(out + ["</resources>", ""]), encoding="utf-8", newline="\n")
write(RES / "values/strings.xml", lambda t: t)
print(f"{len(strings)} texts, {len(plurals)} plurals")
