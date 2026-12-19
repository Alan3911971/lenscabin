import zipfile
jar = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(jar)
libs = [n.split("/")[-1] for n in z.namelist() if n.startswith("BOOT-INF/lib/") and ("mysql" in n.lower())]
print("MYSQL LIBS:", libs)
import hashlib
h = hashlib.sha256(open(jar,"rb").read()).hexdigest()
print("SHA256:", h.upper())
print("SIZE:", len(open(jar,"rb").read()))