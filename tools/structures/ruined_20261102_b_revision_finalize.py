from ruined_20261102_b_revision import *
from PIL import Image,ImageDraw
def main():
 catalog=json.loads((ROOT/'nbt_models/_workspaces/2026-11-02_ruined20/2026-11-02_ruined20_catalog.json').read_text(encoding='utf8'));results=[]
 for old in catalog:
  n=int(old['id'][1:])
  if not 8<=n<=14:continue
  out=ROOT/'nbt_models/single'/old['name_zh']/f'2026-11-02_{old["id"]}_revision_v03'
  cut=json.loads((out/'runtime/parts/whole_cut_manifest.json').read_text(encoding='utf8'));scenes=json.loads((out/'human_scenes.json').read_text(encoding='utf8'));actual=load(cut['parts'][0]['file']);cams=[]
  for k,s in enumerate(scenes):
   x,_,z=s['bounds']['min'];options=[]
   for xx in range(max(2,x-7),min(46,x+10)):
    for zz in range(max(3,z-7),min(45,z+10)):
     dist=((xx-x-1.5)**2+(zz-z-1.5)**2)**.5
     if not 4<=dist<=9:continue
     clear=all(actual.get((math.floor((xx+.5)*(1-t)+(x+1.5)*t),math.floor(3.62*(1-t)+2.3*t),math.floor((zz+.5)*(1-t)+(z+1.5)*t))) in AIR_NAMES for t in [j/30 for j in range(20)])
     if clear and actual.get((xx,2,zz)) in AIR_NAMES and actual.get((xx,3,zz)) in AIR_NAMES and actual.get((xx,1,zz)) in ('minecraft:stone_bricks','minecraft:cracked_stone_bricks','minecraft:mossy_stone_bricks','minecraft:spruce_planks'):
      options.append((abs(xx-x-4)+abs(zz-z-4),xx,zz))
   _,xx,zz=min(options);cams.append(dict(id=f'scene{k+1:02d}',role=s['name'],eye=[xx+.5,3.62,zz+.5],target=[x+1.5,2.3,z+1.5],fov=65))
  if n==8:cams.append(dict(id='damage',role='旧闸拆损与对应落料',eye=[13.5,3.62,20.5],target=[10,3,17],fov=65))
  write(out/'scene_cameras.json',cams)
  subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',cut['master'],'--cameras',str(out/'scene_cameras.json'),'--output',str(out/'previews/scenes_v2'),'--file-prefix',f'2026-11-02_{old["id"]}_','--width','768','--height','512'],check=True)
  # Re-render source with the identical five cameras so comparisons cannot hide changes.
  if not (out/'previews/source').exists():subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',old['master'],'--cameras',str(out/'cameras.json'),'--output',str(out/'previews/source'),'--file-prefix',f'2026-11-02_{old["id"]}_','--width','768','--height','512'],check=True)
  contact=Image.new('RGB',(1536,1596),'#151a20');draw=ImageDraw.Draw(contact)
  comp=Image.new('RGB',(1536,2560));files={}
  for k,v in enumerate(('overview','entry','detail','ceiling','human')):
   filename=f'2026-11-02_{old["id"]}_{v}.png';p=out/'previews/texture'/filename;files[v+'_png']=str(p.resolve());im=Image.open(p);contact.paste(im,((k%2)*768,20+(k//2)*532));draw.text(((k%2)*768+8,(k//2)*532+3),v,fill='white');comp.paste(Image.open(out/'previews/source'/filename),(0,k*512));comp.paste(im,(768,k*512))
  contact.save(out/'previews/contact.png');comp.save(out/'comparison.png')
  sheet=Image.new('RGB',(1536,1596),'#151a20');draw=ImageDraw.Draw(sheet)
  for k in range(6):sheet.paste(Image.open(out/'previews/scenes_v2'/f'2026-11-02_{old["id"]}_scene{k+1:02d}.png'),((k%2)*768,20+(k//2)*532));draw.text(((k%2)*768+8,(k//2)*532+3),f'scene{k+1:02d}',fill='white')
  sheet.save(out/'previews/scenes_contact_v2.png')
  details=json.loads((Path(old['version_dir'])/'details.json').read_text(encoding='utf8'))['details'];survive=[]
  for d in details:
   a,b=d['min'],d['max'];expected=state(d['state'])
   if any(actual.get((x,y,z))==expected for x in range(a[0],b[0]+1) for y in range(a[1],b[1]+1) for z in range(a[2],b[2]+1)):survive.append(d)
  write(out/'details.json',dict(count=len(survive),count_scope='surviving original small features; additional six scenes counted separately',details=survive,new_scene_count=6))
  source=json.loads((out/'source.json').read_text(encoding='utf8'));result=dict(old,version_dir=str(out.resolve()),source_dir=source['source_dir'],master=cut['master'],runtime_nbt=cut['parts'][0]['file'],delivery_dir=str((out/'delivery').resolve()),detail_count=len(survive),new_scene_count=6,narrative_scenes=scenes,comparison_png=str((out/'comparison.png').resolve()),scenes_contact_png=str((out/'previews/scenes_contact_v2.png').resolve()),**files)
  results.append(result);print(n,len(survive),flush=True);write(WORK/'group_b_revision.json',results)
if __name__=='__main__':main()
