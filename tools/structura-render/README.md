# structura-render local installation

Upstream: https://github.com/kirimba1024/structura-render
Pinned package: structura-render[hero]==0.8.3 (the downloaded wheel is retained only in the local workspace).
`source/` is the local unmodified extracted wheel; `.venv/` is a local isolated Python 3.11 environment. Neither directory nor downloaded packages are tracked by Git. The repository contains only the local orchestration scripts and dependency lock file.
`render_batch.py` is a local wrapper that recursively renders NBT files, reuses identical file renders, and writes an HTML gallery and JSON manifest. Input NBT files are read only.

PowerShell, from the SAODG root:
```powershell
$env:STRUCTURA_MINECRAFT_ASSETS = 'C:/Users/xiaju/.gradle/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'
tools/structura-render/.venv/Scripts/python.exe tools/structura-render/render_batch.py
```

Outputs: build/nbt_previews/index.html and matching relative-path PNG files.

Downloaded wheel SHA-256: a55d4270a060b7fcff95fbb6bacaf786647246205398ec699967009d6a4eeae9 (verified against PyPI).
The upstream distribution does not declare a license in its PyPI metadata or include a LICENSE file; retain this as a local downloaded tool and check upstream terms before redistribution.

After rendering, generate contact sheets and a searchable gallery:
```powershell
tools/structura-render/.venv/Scripts/python.exe tools/structura-render/make_contacts.py
tools/structura-render/.venv/Scripts/python.exe tools/structura-render/finalize_gallery.py
```
