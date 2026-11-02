"""Independent readback, visual review sheets and portable corrected-room package."""
import hashlib, html, json, sys, zipfile
from pathlib import Path
from urllib.parse import quote
from PIL import Image, ImageDraw, ImageFont
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'.agents/skills/minecraft-nbt-modeler/scripts'))
from nbt_refine import read_master
from nbt_delivery import verify_delivery
from nbt_model import load
from nbt_collision import check_routes
WORK=ROOT/'nbt_models/_workspaces/2026-11-02_ruined20_revision'
PREFIX='2026-11-02_ruined20_revision'

def main():
    rows=[]
    for g in 'abc':rows+=json.loads((WORK/f'group_{g}_revision.json').read_text(encoding='utf8'))
    rows.sort(key=lambda r:r['id']);assert [r['id'] for r in rows]==[f'r{i:03}' for i in range(1,21)]
    old={r['id']:r for r in json.loads((ROOT/'nbt_models/_workspaces/2026-11-02_ruined20/2026-11-02_ruined20_catalog.json').read_text(encoding='utf8'))}
    for r in rows:
        folder=Path(r['version_dir']);m,w=read_master(Path(r['master']));actual=load(r['runtime_nbt'])
        assert m.size==actual.size and m.blocks==actual.blocks
        d=verify_delivery(r['delivery_dir']);assert d['source_geometry_sha256']==m.fingerprint()
        source,sw=read_master(Path(old[r['id']]['master']))
        assert m.size==source.size and source.fingerprint()!=m.fingerprint()
        changes=[p for p in source.blocks.keys()|m.blocks.keys() if source.get(p)!=m.get(p)]
        ctx=json.loads((folder/'coordinates.json').read_text(encoding='utf8'))
        original_ctx=json.loads((Path(old[r['id']]['version_dir'])/'coordinates.json').read_text(encoding='utf8'))
        assert ctx['targets']==original_ctx['targets'],r['id']+' original targets changed'
        route=check_routes(actual,ctx['start'],ctx['targets']);assert route['passed'],r['id']
        scenes=r.get('narrative_scenes')
        if not scenes:
            for file in ('human_scenes.json','narrative_scenes.json'):
                if (folder/file).exists():scenes=json.loads((folder/file).read_text(encoding='utf8'));break
        if isinstance(scenes,dict):scenes=scenes.get('scenes',scenes.get('narrative_scenes'))
        assert scenes and len(scenes)>=6,r['id']+' missing human narrative scenes'
        r['narrative_scenes']=scenes
        r['human_png']=r.get('human_png',r.get('human_trace_png'))
        assert r['human_png']
        for k in ('overview_png','entry_png','detail_png','ceiling_png','human_png'):
            with Image.open(r[k]) as im:im.verify()
        r.update(size=list(m.size),geometry_sha256=m.fingerprint(),actual_changed_blocks=len(changes),scene_count=len(scenes),independent_readback=True,required_routes_passed=True)
        print(r['id'],len(changes),'changed',len(scenes),'human scenes',flush=True)
    (WORK/(PREFIX+'_catalog.json')).write_text(json.dumps(rows,ensure_ascii=False,indent=2),encoding='utf8')
    font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',20)
    for k in ('entry_png','human_png','detail_png','ceiling_png'):
        im=Image.new('RGB',(1920,5*355),'#171b21');draw=ImageDraw.Draw(im)
        for i,r in enumerate(rows):
            t=Image.open(r[k]).convert('RGB');t.thumbnail((474,312));x=i%4*480;y=i//4*355
            im.paste(t,(x+(480-t.width)//2,y));draw.text((x+6,y+318),r['id']+' '+r['name_zh'],font=font,fill='#e6ddc9')
        im.save(WORK/(PREFIX+'_'+k+'.jpg'),quality=93)
    style='<style>body{background:#171b21;color:#ddd;font:16px system-ui;max-width:1700px;margin:30px auto}img{width:19%;margin:.3%}article{padding:20px;background:#232931;margin:25px 0}a{color:#bcd}p{line-height:1.7}</style>'
    local=[];portable=[]
    archive=WORK/(PREFIX+'.zip')
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
        for r in rows:
            folder=Path(r['version_dir']);base=Path(r['id']+'_'+r['name_zh'])
            title='<h2>'+html.escape(r['id']+' '+r['name_zh'])+'</h2>'
            names=' / '.join(html.escape(s.get('name',s.get('label',''))) for s in r['narrative_scenes'])
            def card(uri):
                extra=next((f for f in [folder/'final_narrative_contact.png',folder/'previews/scenes_contact_v2.png'] if f.exists()),None)
                evidence='' if extra is None else '<p><a href="'+uri(extra)+'">查看六组遗留场景近景</a></p>'
                return '<article>'+title+'<p>'+names+'</p>'+''.join('<a href="'+uri(r[k])+'"><img src="'+uri(r[k])+'"></a>' for k in ('overview_png','entry_png','detail_png','ceiling_png','human_png'))+evidence+'<p><a href="'+uri(r['runtime_nbt'])+'">完整NBT</a></p></article>'
            local.append(card(lambda f:Path(f).as_uri()))
            portable.append(card(lambda f:quote((base/Path(f).relative_to(folder)).as_posix())))
            for f in sorted(folder.rglob('*')):
                if f.is_file() and '__pycache__' not in f.parts:z.write(f,(base/f.relative_to(folder)).as_posix())
            # Frozen actual source, mask and original coordinate/preview evidence.
            sf=Path(old[r['id']]['version_dir'])
            for f in [Path(old[r['id']]['master']),sf/'coordinates.json',sf/'room_description.json',*[Path(old[r['id']][k]) for k in ('overview_png','entry_png','detail_png','ceiling_png')]]:
                z.write(f,(base/'source_evidence'/f.name).as_posix())
        head='<!doctype html><meta charset="utf-8"><title>残败地牢整改版</title>'+style+'<h1>残败地牢20间 · 残损与人类遗留整改</h1><p>从旧版完整主模型恢复；保留尺寸、门和原必要目标。仅静态素材验证，未执行游戏/外部49布局/多人。每间六组用途相关的人类遗留场景，细节计数不代表美术评分。</p>'
        (WORK/(PREFIX+'_gallery.html')).write_text(head+''.join(local),encoding='utf8')
        z.writestr('index.html',head+''.join(portable))
        z.write(WORK/(PREFIX+'_catalog.json'),'catalog.json')
        for f in WORK.glob('reading_record*.json'):z.write(f,'reading_records/'+f.name)
        for f in (ROOT/'tools/structures').glob('*20261102*revision*.py'):z.write(f,'scripts/'+f.name)
        z.writestr('README.txt','整改版20间。解压后打开index.html。完整NBT含空气；delivery为同原点主体/墙层。尺寸/端口/必要目标沿用旧版。保留source_evidence和同机位对照图。未部署到资源目录、房间池或活动存档。游戏加载、真实照明/更新、外部49布局、多人及未声明旋转未验证。')
    with zipfile.ZipFile(archive) as z:assert z.testzip() is None
    (WORK/(PREFIX+'.sha256')).write_text(hashlib.sha256(archive.read_bytes()).hexdigest()+'  '+archive.name+'\n',encoding='utf8')
    print('Complete',len(rows),'rooms',archive.stat().st_size,'bytes')

if __name__=='__main__':main()
