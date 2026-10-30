from pathlib import Path
import argparse, hashlib, json, shutil, time, warnings, html
from PIL import Image, ImageDraw
from structura_render.hero import render_hero
from structura_render.textures import TextureBank

parser = argparse.ArgumentParser()
parser.add_argument('--source', default='build/nbt_models')
parser.add_argument('--output', default='build/nbt_previews')
parser.add_argument('--limit', type=int, default=0)
args = parser.parse_args()
root, out = Path(args.source).resolve(), Path(args.output).resolve()
out.mkdir(parents=True, exist_ok=True)
files = sorted(root.rglob('*.nbt'))
if args.limit: files = files[:args.limit]
bank = TextureBank()
seen, rows = {}, []
started = time.time()
for i, src in enumerate(files, 1):
    rel = src.relative_to(root)
    target = out / rel.with_suffix('.png')
    target.parent.mkdir(parents=True, exist_ok=True)
    digest = hashlib.sha256(src.read_bytes()).hexdigest()
    row = {'source': str(rel), 'image': target.relative_to(out).as_posix(), 'sha256': digest}
    try:
        if not target.exists():
            if digest in seen:
                shutil.copy2(seen[digest], target)
            else:
                with warnings.catch_warnings(record=True) as notices:
                    warnings.simplefilter('always')
                    render_hero(src, target, window=900, orthographic=True, texture_bank=bank)
                row['warnings'] = sorted(set(str(n.message) for n in notices))
        seen[digest] = target
        row['status'] = 'ok'
    except Exception as error:
        row.update(status='error', error=str(error))
    rows.append(row)
    (out/'manifest.json').write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'{i}/{len(files)} {row["status"]} {rel} ({time.time()-started:.1f}s)', flush=True)
    if i % 20 == 0 or i == len(files):
        cards = ''.join(f'<a href="{html.escape(r["image"])}"><img loading="lazy" src="{html.escape(r["image"])}"><span>{html.escape(r["source"])}</span></a>' for r in rows if r['status']=='ok')
        (out/'index.html').write_text('<!doctype html><meta charset="utf-8"><title>NBT previews</title><style>body{background:#eee;font:14px sans-serif}main{display:grid;grid-template-columns:repeat(4,1fr);gap:12px}a{background:white;color:#222;overflow-wrap:anywhere;padding:8px}img{width:100%}span{display:block}</style><h1>NBT structure previews</h1><main>'+cards+'</main>', encoding='utf-8')
print(json.dumps({'total':len(rows),'ok':sum(r['status']=='ok' for r in rows),'seconds':round(time.time()-started,1)}), flush=True)
