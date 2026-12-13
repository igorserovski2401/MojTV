package app.tiviate.data.db

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

// Auxiliary membership only. The main query still enforces visibility and profiles.
internal object RadioCache : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        val ready = db.query("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('moj_radio_v1','moj_radio_pid','moj_radio_ai','moj_radio_au','moj_radio_ad')").use {
            it.moveToFirst() && it.getInt(0) == 5
        }
        if (ready) return
        db.beginTransaction()
        try {
            db.execSQL("DROP TRIGGER IF EXISTS moj_radio_ai")
            db.execSQL("DROP TRIGGER IF EXISTS moj_radio_au")
            db.execSQL("DROP TRIGGER IF EXISTS moj_radio_ad")
            db.execSQL("DROP TABLE IF EXISTS moj_radio_v1")
            db.execSQL("CREATE TABLE moj_radio_v1(channelId INTEGER PRIMARY KEY,pid INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX moj_radio_pid ON moj_radio_v1(pid,channelId)")
            db.execSQL("INSERT OR REPLACE INTO moj_radio_v1(channelId,pid) SELECT c.id,c.playlistId FROM channel c WHERE c.radio = 1 OR c.groupName LIKE '%radio%' OR c.groupName LIKE '%РАДИО%' OR c.groupName LIKE '%Радио%' OR c.groupName LIKE '%радио%' OR c.name LIKE 'radio %' OR c.name LIKE '% radio' OR c.name LIKE '% FM' OR c.name LIKE 'Радио %' OR c.name LIKE 'РАДИО %' OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-4) IN ('.mp3','.aac','.ogg') OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-5) = '.flac'")
            db.execSQL("CREATE TRIGGER moj_radio_ai AFTER INSERT ON channel BEGIN INSERT OR REPLACE INTO moj_radio_v1(channelId,pid) SELECT c.id,c.playlistId FROM channel c WHERE c.id=NEW.id AND (c.radio = 1 OR c.groupName LIKE '%radio%' OR c.groupName LIKE '%РАДИО%' OR c.groupName LIKE '%Радио%' OR c.groupName LIKE '%радио%' OR c.name LIKE 'radio %' OR c.name LIKE '% radio' OR c.name LIKE '% FM' OR c.name LIKE 'Радио %' OR c.name LIKE 'РАДИО %' OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-4) IN ('.mp3','.aac','.ogg') OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-5) = '.flac'); END")
            db.execSQL("CREATE TRIGGER moj_radio_au AFTER UPDATE OF id,playlistId,radio,groupName,name,streamUrl ON channel BEGIN DELETE FROM moj_radio_v1 WHERE channelId=OLD.id; INSERT OR REPLACE INTO moj_radio_v1(channelId,pid) SELECT c.id,c.playlistId FROM channel c WHERE c.id=NEW.id AND (c.radio = 1 OR c.groupName LIKE '%radio%' OR c.groupName LIKE '%РАДИО%' OR c.groupName LIKE '%Радио%' OR c.groupName LIKE '%радио%' OR c.name LIKE 'radio %' OR c.name LIKE '% radio' OR c.name LIKE '% FM' OR c.name LIKE 'Радио %' OR c.name LIKE 'РАДИО %' OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-4) IN ('.mp3','.aac','.ogg') OR substr(lower(substr(c.streamUrl,1,instr(c.streamUrl||'?', '?')-1)),-5) = '.flac'); END")
            db.execSQL("CREATE TRIGGER moj_radio_ad AFTER DELETE ON channel BEGIN DELETE FROM moj_radio_v1 WHERE channelId=OLD.id; END")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
