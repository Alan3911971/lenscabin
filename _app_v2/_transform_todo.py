import re

DQ = chr(34)   # "
SQ = chr(39)   # '
VER = '20261021b'

f = 'todo.html'
s = open(f, encoding='utf-8').read()
orig = s

# 1. CSS links -> versioned
s = s.replace('href="app.css"', 'href="app.css?v=' + VER + '"')
s = s.replace('href="native.css"', 'href="native.css?v=' + VER + '"')

# 2. acts WITH ?id= concat:  "location.href='X.html?id=" + VAR + "'"
pat2 = re.compile(
    DQ + r"location\.href=" + SQ + r"([a-zA-Z0-9_.\-]+\.html)\?id=" + DQ +
    r" \+ ([^ ]+) \+ " + DQ + SQ + DQ
)
s = pat2.sub(DQ + r"AppGo(" + SQ + r"\1?id=" + DQ + r" + \2 + " + DQ + SQ + r")" + DQ, s)

# 3. acts WITHOUT id (double-quoted):  "location.href='X.html'"
pat3 = re.compile(
    DQ + r"location\.href=" + SQ + r"([a-zA-Z0-9_.\-]+\.html)" + SQ + DQ
)
s = pat3.sub(DQ + r"AppGo(" + SQ + r"\1" + SQ + r")" + DQ, s)

# 4. inline onclick attribute:  onclick="location.href='X.html'"
pat4 = re.compile(
    r"onclick=" + DQ + r"location\.href=" + SQ + r"([a-zA-Z0-9_.\-]+\.html)" + SQ + DQ
)
s = pat4.sub(r"onclick=" + DQ + r"AppGo(" + SQ + r"\1" + SQ + r")" + DQ, s)

# 5. JS statement single-quoted:  location.href = 'X.html'  / location.href='X.html'
pat5 = re.compile(r"location\.href\s*=\s*" + SQ + r"([a-zA-Z0-9_.\-]+\.html)" + SQ)
s = pat5.sub(r"AppGo(" + SQ + r"\1" + SQ + r")", s)

# 6. variable jump:  location.href = t.go
s = re.sub(r"location\.href\s*=\s*t\.go\b", "AppGo(t.go)", s)

# 7. linkPage concatenation inside JS string: location.href=\'' + linkPage + '\'"
pat7 = re.compile(r"location\.href=\\'' \+ linkPage \+ '\\'\"")
s = pat7.sub(r"AppGo(\\'' + linkPage + '\\'\")", s)

if s == orig:
    print("WARN: no changes made")
else:
    open(f, 'w', encoding='utf-8').write(s)
    print("OK: todo.html transformed")

# report remaining raw location.href to .html jumps
import re as _re
left = _re.findall(r"location\.href[^;\"']*[\"'][a-zA-Z0-9_.\-]+\.html", s)
print("remaining raw location.href jumps:", len(left))
for x in left:
    print("  >", x[:80])
