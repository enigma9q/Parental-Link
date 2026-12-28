"""Only publish a new Android version on main or an explicit manual release."""
import os
import re
import subprocess
from pathlib import Path

path = "app/build.gradle"

def version(source):
    name, = re.findall(r"""\bversionName\s+['"](\d+\.\d+\.\d+)['"]""", source)
    code, = re.findall(r"\bversionCode\s+(\d+)\b", source)
    return name, int(code)

def numbers(name):
    return tuple(map(int, name.split(".")))

env = os.environ
name, code = version(Path(path).read_text())
publish = False
if env["GITHUB_REF"] == "refs/heads/main":
    if env["GITHUB_EVENT_NAME"] == "push":
        before = env["BEFORE"]
        previous = subprocess.check_output(["git", "show", before + ":" + path], text=True)
        old_name, old_code = version(previous)
        if name != old_name:
            if numbers(name) <= numbers(old_name) or code <= old_code:
                raise SystemExit("Increase both versionName and versionCode for a new release")
            publish = True
    elif env["GITHUB_EVENT_NAME"] == "workflow_dispatch":
        publish = env.get("MANUAL") == "true"

with open(env["GITHUB_OUTPUT"], "a") as out:
    print("tag=v" + name, file=out)
    print("publish=" + str(publish).lower(), file=out)
