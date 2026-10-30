from pathlib import Path
import json, html
root=Path(__file__).resolve().parents[2]/'build'/'nbt_previews'
rows=json.loads((root/'manifest.json').read_text(encoding='utf-8'))
contacts=''.join(f'<a href="{p.relative_to(root).as_posix()}">{html.escape(p.parent.name)} / {p.stem}</a> ' for p in sorted(root.glob('*/contact_*.jpg')))
cards=''.join(f'<a class="card" href="{html.escape(r["image"])}"><img loading="lazy" width="900" height="900" src="{html.escape(r["image"])}"><span>{html.escape(r["source"])}</span></a>' for r in rows if r['status']=='ok')
page='''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>NBT 结构预览</title><style>body{margin:24px;background:#eee;font:14px sans-serif}main{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:12px}.card{background:white;color:#222;overflow-wrap:anywhere;padding:8px;text-decoration:none}img{width:100%;height:auto}span{display:block}input{padding:10px;width:70%;margin:12px 0}details a{display:inline-block;padding:8px}</style><h1>NBT 结构预览</h1>'''
page+=f'<p>{sum(r["status"]=="ok" for r in rows)} / {len(rows)} 张成功；Minecraft 1.20.1 贴图；点击图片查看原图。封顶结构会遮挡内部，切片按原文件分别展示。</p>'
page+='<details><summary>分组缩略总览</summary>'+contacts+'</details><input id="q" placeholder="按目录或文件名筛选" oninput="document.querySelectorAll(\'.card\').forEach(x=>x.hidden=!x.textContent.toLowerCase().includes(this.value.toLowerCase()))"><main>'+cards+'</main></html>'
(root/'index.html').write_text(page,encoding='utf-8')
print('Gallery finalized')
