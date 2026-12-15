import zipfile, os
src = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
fast = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\fapi\rend.jar"))
pats = [
    "com/mojang/renderpearl/api/pipeline/",
    "net/minecraft/client/renderer/LevelRenderer",
    "net/minecraft/client/renderer/OrderedSubmitNodeCollector",
    "net/minecraft/client/renderer/RenderPipelines",
    "net/minecraft/client/renderer/SubmitNodeCollection",
    "net/minecraft/client/renderer/SubmitNodeCollector",
    "net/minecraft/client/renderer/SubmitNodeStorage",
    "net/minecraft/client/renderer/feature/",
    "net/minecraft/client/renderer/rendertype/",
    "net/minecraft/client/renderer/extract/",
    "net/fabricmc/fabric/impl/client/rendering/level/",
    "net/fabricmc/fabric/mixin/client/rendering/Level",
    "net/fabricmc/fabric/api/client/rendering/v1/level/",
]
out = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\dec263.zip"), "w")
seen = 0
for z in (src, fast):
    for n in z.namelist():
        if n.endswith(".class") and any(n.startswith(p) or p in n for p in pats):
            out.writestr(n, z.read(n)); seen += 1
out.close()
print("wrote", seen)
