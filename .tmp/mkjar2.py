import zipfile, os
src = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
pats = [
    "net/minecraft/client/renderer/ShaderManager",
    "net/minecraft/client/renderer/StagedVertexBuffer",
    "net/minecraft/client/renderer/rendertype/PreparedRenderType",
    "net/minecraft/client/renderer/RenderBuffers",
    "net/minecraft/client/renderer/feature/FeatureRenderer",
    "net/minecraft/client/renderer/feature/FeatureFrameContext",
    "net/minecraft/client/renderer/feature/phase/",
]
out = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\dec263b.zip"), "w")
c = 0
for n in src.namelist():
    if n.endswith(".class") and any(p in n for p in pats):
        out.writestr(n, src.read(n)); c += 1
out.close(); print(c)
