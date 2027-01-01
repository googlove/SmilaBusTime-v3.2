import json,tempfile,subprocess,pathlib,xml.etree.ElementTree as ET
root=pathlib.Path("app/src/main")
for xml in root.rglob("*.xml"):ET.parse(xml)
buses=json.loads((root/"assets/data.json").read_text())
with tempfile.TemporaryDirectory() as work:
 f=pathlib.Path(work)/"cases"
 with f.open('w') as out:
  for b in buses:
   dirs=b.get("directionRoutes",{})
   for d in dirs.values():
    offsets=[x['offsetMin'] for x in d['stops']]
    assert sorted(offsets)==offsets
    print(b['number'],d['name'],d['workDays'],';'.join(d['departureTimes']),';'.join(x['name'] for x in d['stops']),';'.join(map(str,offsets)),sep='\t',file=out)
   if not dirs:
    for d in b['routes']:
     for s in d['stops']:print(b['number'],d['direction'],d['workDays'],';'.join(s['times']),sep='\t',file=out)
 subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',work,str(root/'java/com/example/data/repository/Transit.java'),'qa/Check.java'],check=True)
 subprocess.run(['java','-ea','-cp',work,'Check',str(f)],check=True)
feed=json.loads(pathlib.Path("database/feed.json").read_text())
assert feed["routes"]==buses,"Regenerate database/feed.json before releasing"
for bus in buses:
 for route in list(bus.get('directionRoutes',{}).values()) or bus['routes']:
  name=route.get('direction',route.get('name'))
  for time in route.get('departureTimes') or [time for stop in route['stops'] for time in stop['times']]:
   key='|'.join([bus['number'],name,route['workDays'],time])
   days=feed["serviceDays"][key]
   assert all(d in range(1,8) for d in days)
   if bus['number']=='129':
    assert days==([6,7] if 'Вихідні' in route['workDays'] else list(range(1,6)))
print('Structured calendar and #129 OK')

atlas=json.loads((root/"assets/lines.json").read_text())
assert len(atlas["near"])>=60
for b in buses:
 for index,key in enumerate(("forward","backward")):
  shape=atlas[b["number"]][index]
  assert len(shape["line"])>10 and len(shape["stops"])>=2
  assert all(30<x<33 and 48<y<50 for x,y in shape["line"])
  assert all(30<x<33 and 48<y<50 for name,x,y in shape["stops"])
  if b.get("directionRoutes"):
   assert [s["name"] for s in b["directionRoutes"][key]["stops"]]==[p[0] for p in shape["stops"]]
  if b["number"]=="32":
   assert "Плоске" in [p[0] for p in shape["stops"]]
   assert "Плоске" not in [p[0] for p in atlas["32s"][index]["stops"]]
   assert atlas["32s"][index]["line"]!=shape["line"]
print("28 map pairs, stop order, both #32 variants OK")

# Sahaidachnoho -> centre, then check the reverse trip and the actual line.
four=next(b for b in buses if b["number"]=="4")
for i,key in enumerate(("forward","backward")):
    stops=four["directionRoutes"][key]["stops"]
    names=[s["name"] for s in stops]
    if i==0:names.reverse()
    sequence=["Ст. Т. Шевченка","Делікат Шевченка","Павлова","ТЦентр","Сільгосптехніка","Технікум","ЦЕНТР","АС-2"]
    assert [n for n in names if n in sequence]==sequence
    assert not any("Локомотив" in n or n in ("АТБ","Коледж","Переїзд") for n in names)
    line=atlas["4"][i]["line"]
    assert all(p[1:] in line for p in atlas["4"][i]["stops"])
    assert min(((x-31.8939)*73000)**2+((y-49.18995)*111200)**2 for x,y in line)>400**2
print("Route 4: both directions via Shevchenka and Silhosptekhnika OK")
