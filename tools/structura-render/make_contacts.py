from pathlib import Path
import json, math
from PIL import Image, ImageDraw, ImageFont
root=Path(__file__).resolve().parents[2]/'build'/'nbt_previews'
rows=json.loads((root/'manifest.json').read_text(encoding='utf-8'))
groups={}
for row in rows:
    if row['status']=='ok': groups.setdefault(Path(row['source']).parts[0],[]).append(row)
font=ImageFont.truetype('C:/Windows/Fonts/arial.ttf',13)
for group, items in groups.items():
    folder=root/group
    for page in range(math.ceil(len(items)/40)):
        chunk=items[page*40:(page+1)*40]
        sheet=Image.new('RGB',(1500,math.ceil(len(chunk)/5)*260),'#eeeeee')
        draw=ImageDraw.Draw(sheet)
        for j,row in enumerate(chunk):
            x,y=(j%5)*300,(j//5)*260
            with Image.open(root/row['image']) as im:
                im.thumbnail((295,220)); sheet.paste(im,(x+(300-im.width)//2,y))
            label=row['source'].replace('\\','/').removeprefix(group+'/')
            lines=[label[k:k+40] for k in range(0,len(label),40)]
            draw.text((x+4,y+222),'\n'.join(lines[-2:]),fill='black',font=font)
        sheet.save(folder/f'contact_{page+1:02}.jpg',quality=90)
print(f'{len(groups)} group contact sheets written')
