"""Build the versioned timetable. No network or git actions."""
from pathlib import Path
import json,tempfile,subprocess
folder=Path(__file__).resolve().parent
root=folder.parent/'app/src/main'
feed=folder/'feed.json'
data=json.loads(feed.read_text()) if feed.exists() else dict(version=1,points=[],alerts=[],exceptions=[])
data['routes']=json.loads((root/'assets/data.json').read_text())
data['version']+=1
assert len(set(b['number'] for b in data['routes']))==len(data['routes'])
records={}
for b in data['routes']:
    for d in b.get('directionRoutes',{}).values():
        for t in d['departureTimes']:records['|'.join((b['number'],d['name'],d['workDays'],t))]=(d['workDays'],t)
    if not b.get('directionRoutes'):
        for d in b['routes']:
            for s in d['stops']:
                for t in s['times']:records['|'.join((b['number'],d['direction'],d['workDays'],t))]=(d['workDays'],t)
with tempfile.TemporaryDirectory() as dest:
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',dest,str(root/'java/com/example/data/repository/Transit.java'),str(folder/'CalendarExport.java')],check=True)
    result=subprocess.run(['java','-cp',dest,'CalendarExport'],input=''.join(w+'\t'+t+'\n' for w,t in records.values()),text=True,capture_output=True,check=True)
data['serviceDays']={k:list(map(int,v)) for k,v in zip(records,result.stdout.splitlines(),strict=True)}
for k,v in data['serviceDays'].items():
    if not v:print('Review contradictory schedule:',k)
feed.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
print("feed",data['version'],len(records),"calendar keys")
