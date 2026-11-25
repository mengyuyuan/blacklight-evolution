"""Two dedicated server processes exercise a save containing an undelivered bread parcel."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

repo = Path.cwd()
run = Path(sys.argv[1]).resolve()
run.mkdir(parents=True, exist_ok=False)
qa = repo.parent / "blacklight-swarm-qa"
spec = json.loads((qa / "field-duo/launch.json").read_bytes())["server"]
version = next(line.partition("=")[2] for line in (repo / "gradle.properties").read_text("utf8").splitlines() if line.startswith("mod_version="))
jar, = (repo / "build/libs").glob("*"+version+"-bundled.jar")
classes = run / "classes"
classes.mkdir()
libs = [p for p in spec["classpath"].split(";") if p.endswith(".jar") and not Path(p).name.startswith("xz-")]
java = Path(spec["java"])
sandbox = "--sandbox" in sys.argv
partial = "--partial" in sys.argv
assert not partial or sandbox
source = repo / "src/campaignTest/java/com/codex/blacklight/city" / ("SandboxRestart.java" if sandbox else "CivicRestart.java")
subprocess.run([java.with_name("javac.exe"), "-encoding", "UTF-8", "-proc:none", "-d", classes, source],
               env={**os.environ, "CLASSPATH": os.pathsep.join([str(jar), *libs])}, check=True)
shutil.copy2(qa / "field-duo/session-02-fixed/server/eula.txt", run / "eula.txt")
(run / "server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nlevel-type=minecraft\\:flat\nlevel-seed=29\nspawn-monsters=false\n", "ascii")
base = qa / "build/moddev"
legacy = run / "legacy.txt"
lines = (base / "serverLegacyClasspath.txt").read_text("utf8").splitlines()
legacy.write_text("\n".join(p for p in lines if not Path(p).name.startswith("xz-"))+"\n", "utf8")
phases = ("first", "reload")
previous = next((Path(arg).resolve() for arg in sys.argv[2:] if arg not in ("--sandbox","--partial")), None)
if previous is not None:
    shutil.copytree(previous / "world", run / "world")
    shutil.copy2(previous / "first.complete", run / "first.complete")
    phases = ("reload",)
for phase in phases:
    args = [java, ("-Dblacklight.sandboxRestart=" if sandbox else "-Dblacklight.streetRestart=")+phase, "-Dfml.modFolders=blacklight%%"+str(classes)+";blacklight%%"+str(jar),
            "@"+str(base/"serverRunVmArgs.txt"), "-DlegacyClassPath.file="+str(legacy), "-Xmx1600m", "-XX:ActiveProcessorCount=3",
             "-cp", os.pathsep.join(libs), spec["main"], "@"+str(base/"serverRunProgramArgs.txt")]
    if partial: args.insert(1,"-Dblacklight.partialReceipt=true")
    with (run / (phase+".log")).open("wb") as out:
        subprocess.run(args, cwd=run, stdout=out, stderr=subprocess.STDOUT, check=True, timeout=180)
    assert (run / (phase+".complete")).exists(), (run/"restart-failed.txt").read_text() if (run/"restart-failed.txt").exists() else "missing receipt"
(run / "tested.json").write_text(json.dumps({"sha256": hashlib.sha256(jar.read_bytes()).hexdigest(),
                                            "sourceWorld": str(previous) if previous is not None else None}), "utf8")
print((run / "reload.complete").read_text(encoding="utf8"))
