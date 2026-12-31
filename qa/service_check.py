import tempfile,os,sys,pathlib,threading,json,urllib.request,urllib.error,importlib.util
sys.path.insert(0,'service')
with tempfile.TemporaryDirectory() as temp:
 os.environ.update(SMILA_STORE=temp+'/state.json',SMILA_ADMIN='test-admin',SMILA_DRIVER_30='test-driver')
 import server
 s=server.Server(('127.0.0.1',0),server.API)
 threading.Thread(target=s.serve_forever,daemon=True).start()
 def call(path,token='',expected=200,**payload):
  req=urllib.request.Request('http://127.0.0.1:%d/'%s.server_port+path,json.dumps(dict(bus='30',**payload)).encode() if payload else None,{'Authorization':'Bearer '+token})
  try:r=urllib.request.urlopen(req,timeout=4)
  except urllib.error.HTTPError as e:r=e
  assert r.status==expected,(path,r.status)
  return json.load(r)
 v=call('feed')['version']
 call('alert',expected=403,text='x',hours=2)
 assert call('alert','test-admin',text='Зміни',hours=2)['version']==v+1
 call('point','test-admin',lat=49,lon=32,name='Test')
 call('exception','test-admin',date='2027-01-02',time='07:15',action='cancel')
 assert call('feed')['exceptions'][0]['active']==False
 call('exception','test-admin',date='2027-01-02',time='07:15',action='reset')
 assert not call('feed')['exceptions']
 call('report',kind='Їду')
 call('report',expected=429,kind='Їду')
 call('gps','test-driver',lat=49,lon=32,direction='Test')
 live=call('live?bus=30')
 assert live['counts']['Їду']==1 and live['gps']['lon']==32
 call('gps','test-driver',stop=True)
 assert call('live?bus=30')['gps']==None
 s.shutdown()
 print('Feed, alerts, stops, calendar, reports and GPS OK')
