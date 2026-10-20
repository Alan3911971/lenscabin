import zipfile, os
jar = r"D:\workspace-java\lenscabin-platform\mod-admin\target\mod-admin-1.0.0-SNAPSHOT.jar"
out = r"D:\workspace-java\lenscabin-platform\_geo\_javap_tmp"
os.makedirs(out, exist_ok=True)
z = zipfile.ZipFile(jar)
for n in z.namelist():
    if n.endswith("AdminVolcAccountController.class"):
        p = os.path.join(out, "AdminVolcAccountController.class")
        open(p, "wb").write(z.read(n))
        print("EXTRACTED:", p)
        break