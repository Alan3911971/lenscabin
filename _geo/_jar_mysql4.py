import zipfile, hashlib
jar = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(jar)
libs = [n.split("/")[-1] for n in z.namelist() if "mysql" in n.lower()]
lines = ["MYSQL_LIBS_COUNT=%d" % len(libs)]
for l in libs:
    lines.append(l)
lines.append("SHA256=%s" % hashlib.sha256(open(jar,"rb").read()).hexdigest().upper())
lines.append("SIZE=%d" % len(open(jar,"rb").read()))
open(r"D:\workspace-java\lenscabin-platform\_geo\_jar_check3.txt","w",encoding="utf-8").write("\n".join(lines))
print("WROTE")