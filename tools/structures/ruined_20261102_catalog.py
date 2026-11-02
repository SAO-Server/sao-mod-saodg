"""Review and package this session's twenty authored rooms; never installs assets."""
import hashlib
import html
import json
import sys
import zipfile
from urllib.parse import quote
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / '.agents/skills/minecraft-nbt-modeler/scripts'))
from nbt_delivery import verify_delivery
from nbt_refine import read_master
from nbt_model import load
from PIL import Image, ImageDraw, ImageFont

BATCH = ROOT / 'nbt_models/_workspaces/2026-11-02_ruined20'


def main():
    rows = []
    for group in 'abc':
        rows.extend(json.loads((BATCH / f'group_{group}.json').read_text(encoding='utf-8-sig')))
    for row in rows:
        if isinstance(row['id'], int):
            row['id'] = f"r{row['id']:03}"
    rows.sort(key=lambda r: r['id'])
    assert [r['id'] for r in rows] == [f'r{i:03}' for i in range(1, 21)]
    fingerprints = set()
    for row in rows:
        model, walls = read_master(Path(row['master']))
        actual = load(Path(row['runtime_nbt']))
        assert actual.size == model.size and actual.blocks == model.blocks, row['id']
        delivery = verify_delivery(Path(row['delivery_dir']))
        assert delivery['source_geometry_sha256'] == model.fingerprint()
        assert model.fingerprint() not in fingerprints, 'Duplicate complete room geometry'
        fingerprints.add(model.fingerprint())
        assert row['detail_count'] >= 30
        folder = Path(row['version_dir'])
        inventories = [folder/'details.json', folder/'detail_inventory.json']
        inventory = json.loads(next(p for p in inventories if p.exists()).read_text(encoding='utf8'))
        surviving = sum(bool(d['surviving_blocks']) for d in inventory['details']) if inventory['details'] and 'surviving_blocks' in inventory['details'][0] else len(inventory['details'])
        assert inventory['count'] == surviving == row['detail_count']
        reports = list((folder/'validation').glob('*.json'))
        route_reports = []
        for report_file in reports:
            report = json.loads(report_file.read_text(encoding='utf8'))
            for key in ('routes', 'collision'):
                if isinstance(report.get(key), dict):
                    route_reports.append(report[key])
        assert route_reports and all(r['passed'] for r in route_reports), row['id']+' required routes failed'
        for key in ('overview_png', 'entry_png', 'detail_png', 'ceiling_png'):
            with Image.open(row[key]) as im:
                im.verify()
        row.update(geometry_sha256=model.fingerprint(), size=list(model.size),
                   delivery_nbt_count=delivery['actual_nbt_files'],
                   independent_disk_reconstruction=True,
                   runtime_sha256=hashlib.sha256(Path(row['runtime_nbt']).read_bytes()).hexdigest())
    (BATCH / '2026-11-02_ruined20_catalog.json').write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding='utf8')
    font = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 21)
    small = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 16)
    # Separate sheets keep entrance and ceiling evidence readable at review scale.
    for key in ('overview_png', 'entry_png', 'detail_png', 'ceiling_png'):
        canvas = Image.new('RGB', (1920, 5 * 365), '#171b21')
        draw = ImageDraw.Draw(canvas)
        for n, row in enumerate(rows):
            x, y = (n % 4) * 480, (n // 4) * 365
            im = Image.open(row[key]).convert('RGB')
            im.thumbnail((474, 314))
            canvas.paste(im, (x + (480-im.width)//2, y))
            draw.text((x+10, y+316), row['id']+' '+row['name_zh'], font=font, fill='#e5d8bd')
            draw.text((x+10, y+344), f"{row['size']} | {row['detail_count']} 处细节", font=small, fill='#a9b5c4')
        canvas.save(BATCH / f'2026-11-02_ruined20_{key}.jpg', quality=92)
    cards = []
    for row in rows:
        esc = html.escape
        images = ''.join(f'<a href="{Path(row[k]).as_uri()}"><img src="{Path(row[k]).as_uri()}"></a>' for k in ('overview_png','entry_png','detail_png','ceiling_png'))
        cards.append(f'<article><h2>{row["id"]} {esc(row["name_zh"])}</h2><p>{row["detail_count"]} 处细节 · {row["size"]}</p>{images}<p><a href="{Path(row["runtime_nbt"]).as_uri()}">完整 NBT</a> · <a href="{Path(row["version_dir"]).as_uri()}">源文件与验证</a></p></article>')
    page = '<!doctype html><meta charset="utf-8"><title>残败地牢 20 间</title><style>body{background:#14181e;color:#dfdfdf;font:16px system-ui;max-width:1500px;margin:40px auto}article{background:#202730;padding:20px;margin:24px 0;border-radius:10px}img{width:24%;margin:.4%}a{color:#a9c8ef}</style><h1>残败地牢 · 20 间</h1><p>独立作者素材；游戏加载、实际光照、多人及未声明旋转未验证。完整NBT含空气；delivery主体与墙层同原点合成。</p>'+''.join(cards)
    (BATCH / '2026-11-02_ruined20_gallery.html').write_text(page, encoding='utf8')
    archive = BATCH / '2026-11-02_ruined20.zip'
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as out:
        portable_cards = []
        for row in rows:
            folder = Path(row['version_dir'])
            prefix = Path(row['id']+'_'+row['name_zh'])
            def portable(file):
                return quote((prefix/Path(file).relative_to(folder)).as_posix())
            portable_cards.append('<article><h2>'+html.escape(row['id']+' '+row['name_zh'])+'</h2>'+''.join('<a href="'+portable(row[k])+'"><img src="'+portable(row[k])+'"></a>' for k in ('overview_png','entry_png','detail_png','ceiling_png'))+'<p><a href="'+portable(row['runtime_nbt'])+'">完整NBT</a></p></article>')
            for file in sorted(folder.rglob('*')):
                if file.is_file() and '__pycache__' not in file.parts:
                    out.write(file, str(Path(row['id']+'_'+row['name_zh']) / file.relative_to(folder)))
            if row.get('source_dir') and Path(row['source_dir']).resolve() != folder.resolve():
                source = Path(row['source_dir'])
                for file in sorted(source.rglob('*')):
                    if file.is_file() and '__pycache__' not in file.parts:
                        out.write(file, str(Path(row['id']+'_'+row['name_zh'])/'source_draft'/file.relative_to(source)))
            # Preserve every intermediate source used by iterative global refinement.
            seen = {folder.resolve(), Path(row.get('source_dir',folder)).resolve()}
            source = folder
            while (source/'refinement.json').exists():
                record = json.loads((source/'refinement.json').read_text(encoding='utf8'))
                parent = Path(record.get('source', source))
                if parent.is_file():
                    parent = parent.parent
                if not parent.is_dir() or parent.resolve() in seen:
                    break
                seen.add(parent.resolve())
                for file in sorted(parent.rglob('*')):
                    if file.is_file() and '__pycache__' not in file.parts:
                        out.write(file, str(prefix/'source_history'/parent.name/file.relative_to(parent)))
                source = parent
        for file in BATCH.glob('reading_record*.json'):
            out.write(file, 'reading_records/'+file.name)
        for file in (ROOT/'tools/structures').glob('ruined_20261102_*.py'):
            out.write(file, 'scripts/'+file.name)
        out.write(BATCH/'2026-11-02_ruined20_catalog.json', '2026-11-02_ruined20_catalog.json')
        out.writestr('index.html', '<!doctype html><meta charset="utf-8"><title>残败地牢20间</title><style>body{background:#171b21;color:#ddd;font:16px system-ui;margin:30px}img{width:24%}article{margin:30px 0}a{color:#bcd}</style><h1>残败地牢20间</h1>'+''.join(portable_cards))
        out.writestr('README.txt', '残败地牢20间 / Minecraft Java 1.20.1 / DataVersion 3465\n解压后打开index.html查看四视角和完整NBT链接。\n每间单个48xHx48作者单元，door_y=2；坐标和门朝向见各房coordinates.json。\nruntime/parts是含空气的完整模板，delivery是同原点、互不重叠的主体和墙层稀疏NBT；每间两份。\n在空白制作区域导入，完整模板的空气会替换原方块。未安装到资源包、房间池或活动存档。\n已核验格式/状态、先密闭后开门、声明目标静态碰撞、48重组、分层回读。\n仅声明0度；49外部布局、实际游戏加载/光照/更新及多人未执行。\nsource_draft保留适用初稿。精修依据用户本次明确免确认授权，没有制造用户已看图记录。\n')
    print(json.dumps(dict(rooms=len(rows), layers=sum(r['delivery_nbt_count'] for r in rows), min_details=min(r['detail_count'] for r in rows), archive=str(archive)),ensure_ascii=False))


if __name__ == '__main__':
    main()
