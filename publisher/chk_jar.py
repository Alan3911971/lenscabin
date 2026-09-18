import zipfile
p = r"D:\workspace-java\lenscabin-platform\mod-merchant\target\mod-merchant-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(p)
names = z.namelist()
print("entries:", len(names))
hits = [n for n in names if "StoreStaff" in n]
print("StoreStaff hits:", hits)
m2 = [n for n in names if "mod-common" in n and n.endswith(".jar")]
print("mod-common jars:", m2[:3])
