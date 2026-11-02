"""Produce source-bound review sheets and verify all declared B-group chambers."""
from ruined_20261102_b import *
from PIL import Image,ImageDraw
def main():
 result=[]
 for n,(name,concept) in SPECS.items():
  version='2026-11-02_ruined20_v04' if n in (8,9,12,14) else '2026-11-02_ruined20_v03'
  base=ROOT/'nbt_models/single'/name/version;out=base/'refined';draft=base/'draft'
  cut=json.loads((out/'runtime/parts/whole_cut_manifest.json').read_text(encoding='utf8'));runtime=cut['parts'][0]['file'];master=cut['master']
  context=json.loads((out/'coordinates.json').read_text(encoding='utf8'));actual=load(runtime)
  targets=dict(context['targets'])
  for i,(x,y,z) in enumerate(context['interior_probes']):
   choices=[]
   for xx in range(max(1,x-4),min(47,x+5)):
    for zz in range(max(1,z-4),min(47,z+5)):
     if actual.get((xx,2,zz))=='minecraft:air' and actual.get((xx,3,zz))=='minecraft:air' and actual.get((xx,1,zz))=='minecraft:stone_bricks':choices.append((abs(xx-x)+abs(zz-z),xx,zz))
   if choices:
    _,xx,zz=min(choices);targets[f'chamber_{i:02d}']=[xx+.5,2,zz+.5]
  routes=check_routes(actual,context['start'],targets)
  jwrite(out/'validation/all_chamber_routes.json',routes)
  context['targets']=targets;jwrite(out/'coordinates.json',context)
  files={v:out/'previews/texture'/f'2026-11-02_r{n:03d}_{v}.png' for v in ('overview','entry','detail','ceiling')}
  contact=Image.new('RGB',(1536,1064),'#151a20');draw=ImageDraw.Draw(contact)
  for i,(v,p) in enumerate(files.items()):
   contact.paste(Image.open(p),((i%2)*768,20+(i//2)*532));draw.text(((i%2)*768+8,(i//2)*532+3),f'r{n:03d} {v}',fill='white')
  contact.save(out/'previews/contact.png')
  comparison=Image.new('RGB',(1536,2048))
  for i,v in enumerate(files):
   comparison.paste(Image.open(draft/'previews/texture'/f'2026-11-02_r{n:03d}_{v}.png'),(0,i*512));comparison.paste(Image.open(files[v]),(768,i*512))
  comparison.save(out/'comparison.png')
  item=dict(id=f'r{n:03d}',name_zh=name,version_dir=str(out.resolve()),source_dir=str(draft.resolve()),master=master,runtime_nbt=runtime,delivery_dir=str((out/'delivery').resolve()),detail_count=json.loads((out/'details.json').read_text(encoding='utf8'))['count'],routes_passed=routes['passed'],comparison_png=str((out/'comparison.png').resolve()))
  item.update({v+'_png':str(p.resolve()) for v,p in files.items()});result.append(item)
  print(n,len(targets),routes['passed'],flush=True)
 jwrite(WORK/'group_b.json',result)
if __name__=='__main__':main()
