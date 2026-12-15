import zipfile, os
src = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
pats = ["com/mojang/blaze3d/pipeline/PipelineCache", "com/mojang/blaze3d/pipeline/PipelineCache$"]
out = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\dec263c.zip"), "w")
c = 0
for n in src.namelist():
    if n.endswith(".class") and any(p in n for p in pats):
        out.writestr(n, src.read(n)); c += 1
out.close(); print(c)
