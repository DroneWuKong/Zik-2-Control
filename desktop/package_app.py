"""Build and smoke-test a native desktop distribution on the target OS."""

import argparse
from importlib.metadata import distribution
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import sysconfig
import tarfile
import tempfile

HERE = Path(__file__).resolve().parent
VERSION = (HERE / "VERSION").read_text(encoding="utf-8").strip()


def runtime_notices():
    """Collect the notices shipped by the runtime used for this particular build."""
    python_notice = next(p for p in (Path(sys.base_prefix) / "LICENSE.txt",
                                     Path(sysconfig.get_path("stdlib")) / "LICENSE.txt") if p.is_file())
    yield python_notice, "Python"
    installer = distribution("pyinstaller")
    for entry in installer.files or ():
        if entry.name == "COPYING.txt" and ".dist-info" in str(entry):
            yield installer.locate_file(entry), "PyInstaller"
    for name in ("tcl", "tk"):
        for notice in (Path(sys.base_prefix) / "tcl").glob(f"{name}*/license.terms"):
            yield notice, notice.parent.name
        for notice in Path("/usr/share/doc").glob(f"lib{name}[0-9]*/copyright"):
            yield notice, notice.parent.name


def bundle(output):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", VERSION):
        raise ValueError("Invalid desktop version")
    architecture = platform.machine().lower()
    if architecture in {"amd64", "x86_64"}:
        arch = "x64"
    elif architecture in {"aarch64", "arm64"}:
        arch = "arm64"
    else:
        raise RuntimeError(f"Unsupported build architecture: {architecture}")
    windows = sys.platform == "win32"
    if not windows and sys.platform != "linux":
        raise RuntimeError("Build on Windows or Linux")
    system = "windows" if windows else "linux"
    name = f"Zik2Control-{VERSION}-{system}-{arch}"
    output.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="zik-bundle-") as work:
        work = Path(work)
        flags = [
            sys.executable, "-m", "PyInstaller", "--noconfirm", "--clean", "--onefile",
            "--windowed", "--noupx", "--name", name,
            "--paths", str(HERE.parent / "tools"),
            "--workpath", str(work / "build"), "--specpath", str(work),
            "--distpath", str(work / "dist"),
            "--add-data", f"{HERE / 'zik-icon.png'}{os.pathsep}.",
            "--add-data", f"{HERE / 'VERSION'}{os.pathsep}.",
        ]
        if windows:
            flags += ["--icon", str(HERE / "zik-icon.ico")]
        for notice, component in runtime_notices():
            flags += ["--add-data", f"{notice}{os.pathsep}licenses/{component}"]
        subprocess.run(flags + [str(HERE / "zik_desktop.py")], check=True)
        executable = work / "dist" / (name + ".exe" if windows else name)
        # All desktop controls are exercised by the application itself in an explicit
        # simulated session. This also catches missing Tk resources in the frozen app.
        subprocess.run([str(executable), "--self-check"], check=True, timeout=60)
        if windows:
            result = output / executable.name
            shutil.copy2(executable, result)
        else:
            result = output / (name + ".tar.gz")
            with tarfile.open(result, "w:gz", compresslevel=6) as archive:
                archive.add(executable, arcname="Zik2Control")
                archive.add(HERE / "README.md", arcname="README.md")
        print(result)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("dist/desktop"))
    bundle(parser.parse_args().output.resolve())
