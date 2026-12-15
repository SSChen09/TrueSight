import zipfile, os
src = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\mc263-client.jar"))
pats = ["net/minecraft/client/multiplayer/ClientPacketListener", "net/minecraft/network/protocol/game/ClientboundBlockUpdatePacket", "net/minecraft/network/protocol/game/ClientboundSectionBlocksUpdatePacket"]
outpat = os.path.expandvars(r"%TEMP%\cp263")
out = zipfile.ZipFile(os.path.expandvars(r"%TEMP%\dec263e.zip"), "w")
c = 0
for n in src.namelist():
    if n.endswith(".class") and any(n.startswith(p) for p in pats):
        newn = "cp263/" + n.split("net/minecraft/",1)[1]
        out.writestr(newn, src.read(n)); c += 1
out.close(); print(c)
