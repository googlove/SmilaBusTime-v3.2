"""Local pilot server. Place behind a TLS proxy before connecting phones."""
from http.server import BaseHTTPRequestHandler,HTTPServer
from urllib.parse import urlparse,parse_qs
from pathlib import Path
from datetime import date
from collections import Counter
import json,os,secrets,time,math,re
here=Path(__file__).resolve().parent
store=Path(os.environ.get('SMILA_STORE',here/'state.json'))
source=here.parent/'database/feed.json'
reports={}
gps={}
def feed():
    return json.loads((store if store.exists() else source).read_text())
def require(value):
    if not value: raise ValueError()
def persist(data):
    data['version']+=1
    tmp=store.with_suffix('.tmp')
    tmp.write_text(json.dumps(data,ensure_ascii=False))
    tmp.replace(store)
class API(BaseHTTPRequestHandler):
    def reply(self,obj,status=200):
        body=obj if isinstance(obj,bytes) else json.dumps(obj,ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type",("text/html" if isinstance(obj,bytes) else "application/json")+"; charset=utf-8")
        self.send_header("Cache-Control","no-store")
        self.send_header("X-Frame-Options","DENY")
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def log_message(self,*a):pass
    def do_GET(self):
        u=urlparse(self.path)
        if u.path=='/':return self.reply((here/'console.html').read_bytes())
        if u.path=='/feed':return self.reply(feed())
        if u.path!='/live':return self.reply({},404)
        b=parse_qs(u.query).get('bus',[''])[0]
        now=time.time()
        self.server.service_actions()
        counts=Counter(kind for (bus,_),(stamp,kind) in reports.items() if bus==b)
        item=gps.get(b)
        self.reply(dict(counts=counts,gps=None if not item else dict(lat=item[1],lon=item[2],direction=item[3],age=int(now-item[0]))))
    def do_POST(self):
        try:
            n=int(self.headers.get('Content-Length','0'))
            require(0<n<8192)
            x=json.loads(self.rfile.read(n))
            data=feed()
            bus=x['bus']
            require(bus in {r['number'] for r in data['routes']})
            now=time.time()
            if self.path=='/report':
                kind=x['kind']
                require(kind in ['Прибув','Їду','Затримка','Не приїхав','Переповнений','Поломка'])
                client=self.headers.get("X-Real-IP",self.client_address[0]) if os.getenv('SMILA_PROXY')=='1' else self.client_address[0]
                key=(bus,client)
                if key in reports and now-reports[key][0]<60:return self.reply({},429)
                require(len(reports)<10000)
                reports[key]=(now,kind)
                return self.reply(dict(ok=True))
            token=os.getenv('SMILA_DRIVER_'+bus if self.path=='/gps' else 'SMILA_ADMIN','')
            if not token or not secrets.compare_digest(self.headers.get('Authorization',''),'Bearer '+token):
                return self.reply({},403)
            if self.path=='/gps' and x.get('stop'):
                gps.pop(bus,None)
                return self.reply(dict(ok=True))
            if self.path in ['/gps','/point']:
                lat,lon=float(x['lat']),float(x['lon'])
                require(43<lat<54 and 21<lon<41)
                if self.path=='/gps':
                    gps[bus]=(now,lat,lon,str(x['direction'])[:90])
                    return self.reply(dict(ok=True))
                name=x['name'].strip()
                require(0<len(name)<120)
                data['points']=[p for p in data['points'] if p['name']!=name]+[dict(name=name,lat=lat,lon=lon)]
            elif self.path=='/alert':
                text=x['text'].strip()
                require(0<len(text)<=300 and 0<int(x['hours'])<=720)
                data['alerts']=[a for a in data['alerts'] if a['until']>now*1000]
                data['alerts'].append(dict(bus=bus,text=text,until=int((now+int(x['hours'])*3600)*1000)))
            elif self.path=='/exception':
                day=date.fromisoformat(x['date']).isoformat()
                clock=x.get('time','')
                require(not clock or re.fullmatch(r'([01]\d|2[0-3]):[0-5]\d',clock))
                direction=x.get('direction','').strip()
                rule=dict(bus=bus,date=day)
                if clock:rule['time']=clock
                if direction:rule['direction']=direction
                rest=[a for a in data['exceptions'] if {k:v for k,v in a.items() if k!='active'}!=rule]
                if x['action']!='reset':rest.insert(0,dict(**rule,active=x['action']=='add'))
                data['exceptions']=rest
            else:return self.reply({},404)
            persist(data)
            self.reply(dict(version=data['version']))
        except (ValueError,TypeError,KeyError,AttributeError,OverflowError): self.reply({},400)
class Server(HTTPServer):
    def service_actions(self):
        now=time.time()
        for values,ttl in [(reports,900),(gps,90)]:
            for key in list(values):
                if now-values[key][0]>ttl:del values[key]
if __name__=='__main__':
    Server(('127.0.0.1',int(os.getenv('PORT','8091'))),API).serve_forever()
