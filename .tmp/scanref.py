import zipfile, os, sys
jar = os.path.expandvars(r"%TEMP%\mc263-client.jar")
needle = sys.argv[1].encode()
z = zipfile.ZipFile(jar)
for n in z.namelist():
    if not n.endswith(".class"):
        continue
    d = z.read(n)
    if needle in d:
        print(n)
