import zipfile, io
p = r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(p)
inner = z.read("BOOT-INF/lib/mod-common-1.0.0-SNAPSHOT.jar")
zi = zipfile.ZipFile(io.BytesIO(inner))
names = zi.namelist()
print("mod-common entries:", len(names))
hits = [n for n in names if "StoreStaff" in n]
print("StoreStaff:", hits)
