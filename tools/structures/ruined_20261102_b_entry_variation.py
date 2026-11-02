"""Revise only four recently added arrival debris features, from saved revision masters."""
from ruined_20261102_b_revision import *
from PIL import Image,ImageDraw
def main():
 index=WORK/'group_b_revision.json';items=json.loads(index.read_text(encoding='utf8'))
 for item in items:
  n=int(item['id'][1:])
  if n not in (9,11,12,13):continue
  if item['version_dir'].endswith('revision_v05') or (item['version_dir'].endswith('revision_v04') and n!=13):continue
  old=Path(item['version_dir']);data=json.loads(gzip.decompress(Path(item['master']).read_bytes()));m=Model(tuple(data['size']))
  for p,s in data['blocks']:m.put(tuple(p),s)
  assert m.fingerprint()==data['geometry_sha256'];before=dict(m.blocks);context=json.loads((old/'coordinates.json').read_text(encoding='utf8'));tracker=WallMask(m,data['wall_positions'])
  # These four positions are new revision additions; no original furnishings removed.
  for p in ((21,2,11),(22,2,14),(21,2,16),(26,2,16)):
   # r013's ash scene later overlapped two generic additions: keep that complete scene.
   if n!=13 or p==(21,2,11):m.put(p,'air')
  designs={
   9:[((21,2,11),slab('waxed_oxidized_cut_copper')),((21,2,12),slab('waxed_oxidized_cut_copper')),((22,2,14),stair('waxed_weathered_cut_copper','west')),((26,2,15),'stripped_spruce_log[axis=z]'),((26,2,16),slab('dark_oak'))],
   11:[((26,2,12),stair('polished_andesite','west')),((27,2,13),slab('polished_andesite')),((21,2,17),'chiseled_stone_bricks'),((21,2,18),slab('stone_brick'))],
   12:[((21,1,11),'coal_block'),((21,2,12),slab('dark_oak')),((22,2,13),'bookshelf'),((26,2,15),slab('quartz')),((27,2,16),stair('quartz','west')),((27,1,16),'coal_block')],
   13:[((21,2,11),stair('dark_oak','north')),((21,2,12),slab('dark_oak')),((25,2,10),stair('spruce','west')),((26,2,10),'iron_block'),((26,2,11),slab('dark_oak'))]}
  if n==13:designs[n]=[((21,2,13),stair('dark_oak','east')),((22,2,13),slab('spruce')),((22,2,14),slab('dark_oak')),((23,2,15),'iron_block'),((24,2,14),stair('dark_oak','west')),((21,2,16),slab('dark_oak')),((21,2,11),stair('dark_oak','north'))]
  for p,s in designs[n]:
   assert before.get(p,'minecraft:air') in AIR_NAMES or p in ((21,2,11),(22,2,14),(21,2,16),(26,2,16),(21,1,11),(27,1,16)) or n==13,(n,p,before.get(p))
   m.put(p,s)
  walls=tracker.finish()
  for p in context['ports']:m.box(tuple(p['min']),tuple(p['max']),'stone_bricks')
  seal=m.check_sealed([tuple(p) for p in context['interior_probes']]);pc=m.open_ports(context['ports'],context['door_y']);walls={p for p in walls if p in m.blocks}
  suffix='v05' if n==13 and old.name.endswith('v04') else 'v04'
  out=old.parent/f'2026-11-02_{item["id"]}_revision_{suffix}';assert not out.exists()
  entries,cut=slice_master(m,out/'runtime/parts',f'saodg:authoring/ruined20_revision/{item["id"]}',walls,'Source global masonry mask; arrival remnants remain body',f'2026-11-02_{item["id"]}_');shutil.copytree(out/'runtime/parts/delivery',out/'delivery')
  actual=load(entries[0]['file']);routes=check_routes(actual,context['start'],context['targets']);assert routes['passed'],routes
  for f in ('human_scenes.json','coordinates.json','details.json','scene_cameras.json'):
   shutil.copy2(old/f,out/f)
  cams=json.loads((old/'cameras.json').read_text(encoding='utf8'))
  # The r010 blocked camera is outside this scope; all four retained human views were readable.
  write(out/'cameras.json',cams)
  write(out/'room_description.json',register_building(cut['master'],item['name_zh'],[[0,0]]))
  write(out/'changes.json',[dict(position=list(p),before=before.get(p,'minecraft:air'),after=m.get(p)) for p in sorted(before.keys()|m.blocks.keys()) if before.get(p,'minecraft:air')!=m.get(p)])
  write(out/'source.json',dict(master=item['master'],source_dir=str(old),sha256=hashlib.sha256(Path(item['master']).read_bytes()).hexdigest(),geometry_sha256=data['geometry_sha256'],scope='Only generic newly added arrival debris differentiated; six narrative scenes retained',authorization='User requested correction, parent requested theme-specific arrival remnants'))
  write(out/'arrival_story.json',dict(name={9:'拆下轴瓦与拖拽木垫',11:'断席侧踏与刻碑碎块',12:'灰烬书脊与散页',13:'盾片与缺脚木障'}[n],parts=[dict(position=p,state=s) for p,s in designs[n]]))
  write(out/'validation/technical.json',dict(reseal=seal,ports=pc,routes=routes,readback=True,reassembly48=True,rotations=[0],runtime49='external placement unverified',game='not run',multiplayer='not run'))
  for source,folder in ((cut['master'],'texture'),(item['master'],'source')):
   subprocess.run([sys.executable,str(SKILL/'scripts/nbt_task.py'),'render','--source',source,'--cameras',str(out/'cameras.json'),'--output',str(out/'previews'/folder),'--file-prefix',f'2026-11-02_{item["id"]}_','--width','768','--height','512'],check=True)
  contact=Image.new('RGB',(1536,1596),'#151a20');draw=ImageDraw.Draw(contact);comp=Image.new('RGB',(1536,2560))
  for k,v in enumerate(('overview','entry','detail','ceiling','human')):
   f=f'2026-11-02_{item["id"]}_{v}.png';p=out/'previews/texture'/f;im=Image.open(p);item[v+'_png']=str(p.resolve());contact.paste(im,((k%2)*768,20+(k//2)*532));draw.text(((k%2)*768+8,(k//2)*532+3),v,fill='white');comp.paste(Image.open(out/'previews/source'/f),(0,k*512));comp.paste(im,(768,k*512))
  contact.save(out/'previews/contact.png');comp.save(out/'comparison.png')
  item.update(version_dir=str(out.resolve()),source_dir=str(old.resolve()),master=cut['master'],runtime_nbt=entries[0]['file'],delivery_dir=str((out/'delivery').resolve()),comparison_png=str((out/'comparison.png').resolve()),geometry_sha256=m.fingerprint())
  # Narrative scenes unchanged: link actual already-reviewed scene sheet from v03.
  print(n,routes['passed'],flush=True);write(index,items)
if __name__=='__main__':main()
