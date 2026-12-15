import zipfile, os
src = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
pats = ["net/minecraft/client/Options", "net/minecraft/client/renderer/rendertype/RenderTypes", "net/minecraft/client/renderer/rendertype/RenderSetup", "net/minecraft/client/renderer/rendertype/RenderType"]
out = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\dec263d.zip"), "w")
c = 0
for n in src.namelist():
    if n.endswith(".class") and any(n.startswith(p) for p in pats) and "$" not in n:
        out.writestr(n, src.read(n)); c += 1
out.close(); print(c)
