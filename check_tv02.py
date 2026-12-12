"""Offline checks with the exported Room schema and the actual Kotlin SQL fragments."""
import json,re,sqlite3
from pathlib import Path
src=Path("app/src/main/java/app/tiviate")
def read(name):return (src/(name+".kt")).read_text()
db=sqlite3.connect(':memory:')
for e in json.loads(next(Path("app/schemas").glob("*/9.json")).read_text())["database"]["entities"]:
 if e["tableName"] in ("channel","group_pref","kids_group"):
  db.execute(e["createSql"].replace("${TABLE_NAME}",e["tableName"]))
def insert(idx,name,group,hidden=0,pid=1):
 db.execute("INSERT INTO channel(id,playlistId,stableKey,number,name,groupName,streamUrl,sortIndex,syncStamp,hidden) VALUES (?,?,?,?,?,?,?,?,?,?)",(idx,pid,str(idx),idx,name,group,"https://example.invalid/"+str(idx),idx,1,hidden))
insert(1,"Test","MK")
sql=re.search(r'db.execSQL\("([^"]+)"\)',read("data/db/Migrations").split("val MIGRATION_9_10")[1])[1]
db.execute(sql)
assert db.execute("select id,groupName,radio from channel").fetchone()==(1,"MK",0)
print("PASS SQLite 9 to 10, existing row and group kept")
insert(2,"A","Radio");insert(3,"B","HR");insert(4,"C","Радио");insert(5,"Hidden FM","MK",1)
insert(6,"Radio Test","SK");insert(7,"Radio Test","SK",0,2);insert(8,"Radio Live","Hidden");insert(9,"X FM",None)
db.execute("update channel set radio=1 where id=3")
db.execute("insert into group_pref(playlistId,name,hidden) values(1,'Hidden',1)")
q=read('data/ChannelQuery')
def fragment(a,b):return ''.join(re.findall(r'"([^"]*)"',q.split(a,1)[1].split(b,1)[0]))
kids=fragment("const val KIDS_OK","/**")
visible=fragment("const val VISIBLE","data class Parts")+kids
where=fragment("Category.Radio -> Parts(","orderFor(sort)").replace('$visible',visible)
def found():return [r[0] for r in db.execute("select c.id from channel c where "+where+" order by c.id",(1,))]
assert found()==[2,3,4,6,9],found()
db.execute("insert into kids_group values(1,'HR')")
assert found()==[3],found()
print("PASS radio flag, group, FM, Cyrillic, hidden rows, hidden groups, playlist isolation, kids")
cards=re.findall('"option_([^"]+)"',read('data/Settings').split('val DEFAULT_OPTION_CARDS = listOf(')[1].split(')')[0])
assert len(set(cards))==len(cards)
for card in cards:
 assert '"option_'+card+'"' in read('ui/organise/Managers'),card
assert cards[:6]==['channels','guide','vod','radio','record','recordings']
print("PASS",len(cards),"option labels and default order")
files=list(Path('app/src/main/assets/i18n').glob('*.json'))
for p in files:json.loads(p.read_bytes())
for lang in ['de','hr','sr','sr-Latn','mk','sl']:
 d=json.loads(Path('app/src/main/assets/i18n/'+lang+'.json').read_bytes())
 assert all(d[k] for k in ('Radio','Seek previews','Adaptive HD, 15 min maximum rewind.','Recently played','Not enough free storage'))
print("PASS",len(files),"JSON files and six regional translations")
