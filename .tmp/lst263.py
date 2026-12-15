import zipfile, os, re
z = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
names = z.namelist()
pat = re.compile(r"(SubmitNode|RenderType|RenderSetup|RenderPipelines|FeatureRenderDispatcher|LevelRenderer[^/]*\.class|CustomFeatureRenderer|FeatureFrame|RenderPipeline)")
out = [n for n in names if pat.search(n)]
for n in out[:120]:
    print(n)
print("total", len(out))
