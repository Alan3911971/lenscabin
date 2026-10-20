import zipfile
jar = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
z = zipfile.ZipFile(jar)
libs = [n for n in z.namelist() if n.startswith("BOOT-INF/lib/") and ("mysql" in n.lower() or "connector" in n.lower())]
print("MYSQL LIBS:", libs)
all_libs = [n.split("/")[-1] for n in z.namelist() if n.startswith("BOOT-INF/lib/")]
print("TOTAL LIBS:", len(all_libs))
print("SAMPLE:", all_libs[:10])