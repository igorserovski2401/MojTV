from pathlib import Path
import sqlite3,re,statistics,time
base=Path(__file__).resolve().parents[1]/'app/src/main/java/app/tiviate/data'
queries=re.findall(r'db.execSQL\("([^"]+)"\)',(base/'db/RadioCache.kt').read_text())
assert len(queries)==10
c=sqlite3.connect(':memory:')
c.executescript('''create table channel(id integer primary key autoincrement,playlistId integer,radio integer,groupName text,name text,streamUrl text,hidden integer default 0,sortIndex integer default 0);
create index idx on channel(playlistId,sortIndex);
create table kids_group(playlistId integer,name text);
create table group_pref(playlistId integer,name text,hidden integer);''')
def add(i,p,r,g,n,url,h=0):
 c.execute('insert into channel values(?,?,?,?,?,?,?,?)',(i,p,r,g,n,url,h,i))
add(1,1,1,None,'X','live')
add(2,1,0,'Radio HR','Test','/stream')
add(3,1,0,'HR','Test','test.flac?key=1')
add(4,1,0,'MK','Test','test.aac?key=1')
add(5,1,0,'MK','TV','tv.ts')
for x in queries:c.execute(x)
def ids():
 return [x[0] for x in c.execute('select channelId from moj_radio_v1 where pid=1 order by 1')]
assert ids()==[1,2,3,4]
add(6,1,0,'Радио','MK','live')
add(7,2,1,'Other','Test','live')
add(8,1,1,'Secret','Test','live',1)
assert ids()==[1,2,3,4,6,8]
c.execute("update channel set groupName='TV' where id=2")
c.execute("update channel set name='Test FM' where id=5")
c.execute('delete from channel where id=3')
assert ids()==[1,4,5,6,8]
s=(base/'ChannelQuery.kt').read_text()
kids=re.search('const val KIDS_OK =\\s*"([^"]+)"',s)[1]
visible=''.join(re.findall('"([^"]+)"',s.split('const val VISIBLE =')[1].split('data class Parts')[0]))+kids
where=re.search(r'"(c.playlistId = .*?moj_radio_v1.*?)"',s)[1].replace('$visible',visible)
def result():return [x[0] for x in c.execute('select c.id from channel c where '+where+' order by c.sortIndex',(1,1))]
assert result()==[1,4,5,6]
c.execute("insert into group_pref values(1,'MK',1)")
assert result()==[1,6]
c.execute("insert into kids_group values(1,'Радио')")
assert result()==[6]
c.execute('delete from kids_group');c.execute('delete from group_pref')
c.execute('delete from channel')
assert ids()==[]
c.executemany("insert into channel values(?,1,?,'TV','Test','https://example.invalid/live',0,?)",((i,int(i%20==0),i) for i in range(1,50001)))
assert len(result())==2500
print('Backfill, insert, edit, delete, playlist, kids, hidden, groups, signed URLs OK')
print(list(c.execute('explain query plan select c.id from channel c where '+where+' order by c.sortIndex',(1,1))))
t=[]
for _ in range(10):
 a=time.perf_counter();result();t.append((time.perf_counter()-a)*1000)
print('50k median ms',statistics.median(t))
