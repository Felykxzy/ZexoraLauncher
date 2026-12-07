import argparse, json, pathlib, zipfile
p=argparse.ArgumentParser()
p.add_argument("--mod",required=True,type=pathlib.Path)
p.add_argument("--native",required=True,type=pathlib.Path)
p.add_argument("--output",required=True,type=pathlib.Path)
a=p.parse_args()
if not a.mod.is_file() or not a.native.is_file(): p.error("Missing build output")
a.output.parent.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(a.output,"w",zipfile.ZIP_DEFLATED) as z:
 z.writestr("instance.cfg","[General]\nname=Zexora Engine Experimental\nInstanceType=OneSix\n")
 z.writestr("mmc-pack.json",json.dumps({"formatVersion":1,"components":[{"uid":"net.minecraft","version":"1.21.4","important":True},{"uid":"net.fabricmc.fabric-loader","version":"0.16.10"}]},indent=2))
 z.write(a.mod,".minecraft/mods/"+a.mod.name)
 z.write(a.native,".minecraft/zexora-native/"+a.native.name)
 z.writestr(".minecraft/config/zexora-engine.properties","preset=BALANCED\nexperimental=false\n")
