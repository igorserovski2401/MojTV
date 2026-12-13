package app.tiviate

import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.tiviate.data.db.ChannelEntity
import app.tiviate.ui.*
import app.tiviate.ui.player.*
import app.tiviate.ui.components.RadioBody
import app.tiviate.ui.theme.TiviateTheme
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class GlassShots {
    @Test fun screens() {
        val instr = InstrumentationRegistry.getInstrumentation()
        val ui = instr.uiAutomation
        fun shot(name: String) {
            Thread.sleep(1500)
            android.util.Log.i("GlassCapture",name)
            Thread.sleep(2600)
            val bitmap = ui.takeScreenshot() ?: return
            java.io.File(instr.targetContext.getExternalFilesDir(null),name+".png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            bitmap.recycle()
        }
        val mode = mutableIntStateOf(0)
        val rows = listOf("Otvoreni", "Radio Dalmacija", "Antena Zagreb", "HRT HR 1", "Bravo!", "Extra FM", "Radio Split", "Radio Sljeme", "Bayern 3", "Radio Uno", "Kanal 77", "Radio Beograd", "Radio Slovenija").mapIndexed { i,n ->
            ChannelEntity(id=i+1L,playlistId=1,stableKey=n,number=i+1,name=n,groupName=when(i){
                8 -> "Deutschland"; 9 -> "Italia"; 10 -> "Македонија"; 11 -> "Srbija"; 12 -> "Slovenija"; else -> "Hrvatska"
            },logoUrl=null,streamUrl="",tvgId=null,tvgName=null,userAgent=null,referrer=null,epgRef=null,logoFallback=null,catchupDays=null,sortIndex=i,syncStamp=0,radio=true)
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Thread.sleep(2300)
            shot("MojTV-Start")
            scenario.onActivity { activity ->
                I18n.use(activity,"de")
                val graph = (activity.application as TiviateApp).graph
                activity.setContent {
                    TiviateTheme(app.tiviate.data.AppSettings(language = "de")) {
                        CompositionLocalProvider(LocalGraph provides graph, LocalFormFactor provides FormFactor.TV) {
                            if(mode.intValue == 0) {
                                val keys = listOf(DockTags.LIVE,DockTags.DISCOVER,"series",DockTags.GUIDE,"favorites","search",DockTags.RADIO,"sports","groups","recent","profiles",DockTags.LIBRARY,DockTags.SETTINGS)
                                val names = listOf("Live TV","Movies","Series","TV Guide","Favorites","Search","Radio","Sports","Groups","Recent","Profiles","Recordings","Settings")
                                GlassMenu(keys.mapIndexed { i,k -> DockItem(k,t(names[i]),DockTags.icon(k)) { if(k==DockTags.RADIO) mode.intValue=1 } }, DockTags.RADIO,{}, {},null,"HRT 1")
                            } else RadioBody(rows,1,setOf("Radio Dalmacija","Bravo!"),rows[1],{},{},{})
                        }
                    }
                }
            }
            shot("MojTV-Glass")
            instr.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(500)
            val worked = mode.intValue==1
            if(!worked) scenario.onActivity { mode.intValue=1 }
            Thread.sleep(700)
            instr.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            instr.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            shot("MojTV-Radio-Glass")
            check(worked) { "OK did not open Radio" }
        }
    }
}
